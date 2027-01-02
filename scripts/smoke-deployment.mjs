// Explicitly creates disposable acceptance accounts; never uses existing player accounts.
import assert from 'node:assert/strict'
import { randomBytes, randomUUID } from 'node:crypto'
import { mkdir, readFile, writeFile } from 'node:fs/promises'
import { dirname, resolve } from 'node:path'
import { smokeChoice, starterResources } from './smoke-fixtures.mjs'

const base = process.env.SMOKE_BASE_URL?.replace(/\/$/, '')
assert(base && /^https?:\/\//.test(base), 'Set SMOKE_BASE_URL to the disposable deployment')
const stateFile = resolve(process.env.SMOKE_STATE_FILE || '.local/deployment-smoke.json')
const mode = process.argv[2] || 'test'
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
async function api(path, body, token) {
  const response = await fetch(`${base}/api${path}`, {
    method: body === undefined ? 'GET' : 'POST',
    headers: { 'Content-Type': 'application/json', ...(token ? { satoken: token } : {}) },
    ...(body === undefined ? {} : { body: JSON.stringify(body) }),
    signal: AbortSignal.timeout(15000),
  })
  const result = await response.json()
  assert(response.ok && result.code === 0, `${path}: HTTP ${response.status}, ${result.message}`)
  return result.data
}
async function login(account) {
  const result = await api('/auth/login', { username: account.username, password: account.password })
  return result.tokenValue
}
async function connect(token) {
  const url = new URL('/ws/game', base)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  url.searchParams.set('token', token)
  const socket = new WebSocket(url)
  const frames = []
  socket.addEventListener('message', event => frames.push(JSON.parse(event.data)))
  await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('WebSocket upgrade timed out')), 15000)
    socket.addEventListener('open', () => { clearTimeout(timer); resolve() }, { once: true })
    socket.addEventListener('error', () => { clearTimeout(timer); reject(new Error('WebSocket upgrade failed')) }, { once: true })
  })
  return {
    socket, frames,
    send(type, payload) { const reqId = randomUUID(); socket.send(JSON.stringify({ type, reqId, ts: Date.now(), payload })); return reqId },
    async wait(predicate, start = 0) {
      const deadline = Date.now() + 15000
      while (Date.now() < deadline) {
        const found = frames.slice(start).find(predicate)
        if (found) return found
        await sleep(30)
      }
      throw new Error(`Expected WebSocket frame timed out; received types: ${frames.slice(start).map(f => f.type)}`)
    },
  }
}
async function prepare() {
  try { await readFile(stateFile); throw new Error('State file already exists; use a fresh filename') }
  catch (error) { if (error.code !== 'ENOENT') throw error }
  const suffix = randomBytes(4).toString('hex')
  const accounts = []
  let gmToken
  for (const [index, label] of ['甲', '乙'].entries()) {
    const account = { username: `p6${index}_${suffix}`, password: randomBytes(20).toString('base64url'), daoName: `联调${label}${suffix.slice(0, 4)}` }
    await api('/auth/register', account)
    const auth = await api('/auth/login', account)
    if (index === 0) { assert.equal(auth.role, 'GM', 'Use an empty acceptance deployment with FIRST_USER_GM=true'); gmToken = auth.tokenValue }
    account.userId = auth.userId
    account.playerId = (await api('/player/create', { daoName: account.daoName, avatarCode: index ? 'actor_cultivator_white' : 'actor_cultivator_cyan' }, auth.tokenValue)).id
    for (const itemCode of ['equip_jade_sword', 'equip_bronze_mirror', 'elixir_breakthrough', 'elixir_hp_small', 'elixir_mp_small', 'elixir_minor_tonic']) {
      await api('/gm/grant', {
        playerId: account.playerId, ...(itemCode === 'equip_jade_sword' ? starterResources : {}),
        stamina: 100, itemCode, quantity: itemCode.startsWith('equip_') ? 1 : 10,
      }, gmToken)
    }
    accounts.push(account)
    if (index) await api('/auth/logout', {}, auth.tokenValue)
  }
  await api('/auth/logout', {}, gmToken)
  await mkdir(dirname(stateFile), { recursive: true })
  await writeFile(stateFile, JSON.stringify({ base, accounts, preparedAt: new Date().toISOString() }, null, 2), { mode: 0o600 })
  console.log('Prepared two isolated acceptance accounts; credentials saved only to ignored local state.')
}
async function verifyPersistence(state) {
  for (const account of state.accounts) {
    const token = await login(account)
    try {
      const player = await api('/player/me', undefined, token)
      assert.equal(player.id, account.playerId)
      assert.equal(player.daoName, account.daoName)
      if (state.verified) {
        assert(player.realmOrder >= (account.verifiedRealmOrder || 1))
        assert((await api('/chat/history?channel=WORLD&limit=100', undefined, token)).some(message => message.content === state.chatMarker))
      }
    } finally { await api('/auth/logout', {}, token) }
  }
  console.log('PASS: fresh login after restart retained player progression and persisted chat.')
}
async function test(state) {
  const tokens = [], sockets = []
  try {
    for (const account of state.accounts) tokens.push(await login(account))
    for (const token of tokens) sockets.push(await connect(token))
    const [a, b] = sockets
    for (const connection of sockets) {
      const id = connection.send('PING', null)
      await connection.wait(frame => frame.type === 'PONG' && frame.reqId === id)
    }
    const online = await api('/chat/online', undefined, tokens[0])
    for (const account of state.accounts) assert(online.players.some(player => player.playerId === account.playerId || player.id === account.playerId))
    state.chatMarker = `Phase6-${randomUUID()}`
    a.send('CHAT_SEND', { channel: 'WORLD', content: state.chatMarker })
    await Promise.all(sockets.map(connection => connection.wait(frame => frame.type === 'CHAT_MSG' && frame.payload.content === state.chatMarker)))
    const reply = `${state.chatMarker}-reply`
    b.send('CHAT_SEND', { channel: 'WORLD', content: reply })
    await a.wait(frame => frame.type === 'CHAT_MSG' && frame.payload.content === reply)
    console.log('PASS: reverse-proxied WebSocket upgrade, heartbeat, presence and bidirectional world chat.')
    // Starter income is fractional (0.126 XP/s); wait for one whole XP before settling.
    await sleep(9000)
    const idle = await api('/idle/settle', {}, tokens[0])
    assert(idle.deltaSec > 0 && idle.rewards.exp > 0)
    let battle, choiceSeen = false
    async function fight(snapshot, full) {
      let current = snapshot
      async function act(payload) {
        const start = a.frames.length
        const id = a.send('BATTLE_ACTION', { battleId: current.battleId, expectedRevision: current.revision, ...payload })
        const frame = await a.wait(frame => frame.reqId === id && ['BATTLE_UPDATE', 'ERROR'].includes(frame.type), start)
        assert.notEqual(frame.type, 'ERROR', `Battle action failed: ${JSON.stringify(frame.payload)}`)
        assert(frame.payload.revision > current.revision)
        current = frame.payload
      }
      if (full) {
        const skill = current.skills.find(skill => skill.mpCost > 0 && skill.remainingCooldown === 0)
        assert(skill, 'Starter spell available')
        await act({ actionType: 'CAST_SKILL', skillCode: skill.code })
        assert(current.player.mp < snapshot.player.mp, 'Spell consumed MP')
        const hp = current.items.find(item => item.itemCode === 'elixir_hp_small')
        assert(hp, 'HP potion exists')
        if (current.player.hp < current.player.maxHp) await act({ actionType: 'USE_ITEM', itemId: hp.itemId })
        const mp = current.items.find(item => item.itemCode === 'elixir_mp_small')
        await act({ actionType: 'USE_ITEM', itemId: mp.itemId })
        const restored = await api('/battle/current', undefined, tokens[0])
        assert.equal(restored.battleId, current.battleId)
        assert.equal(restored.revision, current.revision)
      }
      for (let n = 0; current.status === 'ACTIVE' && n < 80; n++) {
        const hp = current.items.find(item => item.itemCode === 'elixir_hp_small' && item.quantity > 0 && item.remainingCooldown === 0 && item.used < item.combatUseLimit)
        const spell = current.skills.find(skill => skill.remainingCooldown === 0 && skill.mpCost <= current.player.mp && !/护|治疗|灵符/.test(skill.name))
        await act(current.player.hp < current.player.maxHp * 0.5 && hp ? { actionType: 'USE_ITEM', itemId: hp.itemId } : spell ? { actionType: 'CAST_SKILL', skillCode: spell.code } : { actionType: 'ATTACK' })
      }
      assert.equal(current.status, 'VICTORY', 'Battle finished with victory')
      assert(current.rewards.exp > 0)
      return current
    }
    for (let n = 0; n < 100 && (!battle || !choiceSeen); n++) {
      // Event selection is random; refill only our generated fixture so a rare streak
      // cannot turn network/deployment verification into a stamina waiting test.
      if (n > 0 && n % 10 === 0) {
        await api('/gm/grant', { playerId: state.accounts[0].playerId, stamina: 100 }, tokens[0])
      }
      const step = await api('/explore/step', {}, tokens[0])
      if (step.type === 'CHOICE') {
        await api('/explore/choice', smokeChoice(step.event), tokens[0])
        choiceSeen = true
      }
      if (step.type === 'COMBAT') {
        await fight(step.battleState, !battle)
        battle = true
      }
    }
    assert(choiceSeen && battle, 'Encountered both branching event and combat')
    console.log('PASS: idle settlement, branching exploration, spell MP, available battle potions, authoritative restore and victory rewards.')
    let player = await api('/player/me', undefined, tokens[0])
    for (const code of ['equip_jade_sword', 'equip_bronze_mirror']) {
      const item = player.items.find(item => item.itemCode === code && item.status === 'BAG')
      assert(item, `Equipment available: ${code}`)
      await api(`/items/${item.id}/equip`, {}, tokens[0])
      player = await api('/player/me', undefined, tokens[0])
    }
    const start = b.frames.length
    for (let n = player.realmOrder; n < 3; n++) assert((await api('/player/breakthrough', { pillCount: 1 }, tokens[0])).success)
    await b.wait(frame => frame.type === 'SYSTEM_BROADCAST', start)
    const regions = await api('/explore/regions', undefined, tokens[0])
    assert(regions.regions.some(region => region.code === 'mist_bamboo' && region.unlocked))
    await api('/idle/switch-region', { regionCode: 'mist_bamboo' }, tokens[0])
    await api('/explore/region', { regionCode: 'mist_bamboo' }, tokens[0])
    state.accounts[0].verifiedRealmOrder = 3
    state.verified = true
    await writeFile(stateFile, JSON.stringify(state, null, 2), { mode: 0o600 })
    console.log('PASS: equipment, guaranteed pill breakthroughs, new region unlock and broadcast to second client.')
  } finally {
    for (const connection of sockets) connection.socket.close()
    for (const token of tokens) await api('/auth/logout', {}, token).catch(() => {})
  }
}
if (mode === 'prepare') await prepare()
else {
  const state = JSON.parse(await readFile(stateFile, 'utf8'))
  assert.equal(state.base, base, 'State file belongs to another deployment')
  assert(state.accounts.every(account => /^p6[01]_[a-f0-9]{8}$/.test(account.username)), 'Only generated acceptance accounts may be used')
  if (mode === 'persistence') await verifyPersistence(state)
  else if (mode === 'test') await test(state)
  else throw new Error(`Unknown mode: ${mode}`)
}
