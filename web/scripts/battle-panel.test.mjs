import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { runInNewContext } from 'node:vm'
import { compileScript, parse } from '@vue/compiler-sfc'
import ts from 'typescript'
import * as vue from 'vue'

// Run directly: node web/scripts/battle-panel.test.mjs
// Compile the real script setup, then mount it with Vue's renderer and lifecycle.
// Only rendering, transport, audio, and browser APIs are replaced; no source rewriting.
const panelUrl = new URL('../src/components/battle/BattlePanel.vue', import.meta.url)
const { descriptor, errors } = parse(await readFile(panelUrl, 'utf8'), { filename: fileURLToPath(panelUrl) })
assert.deepEqual(errors, [], 'BattlePanel.vue must parse')
const script = compileScript(descriptor, { id: 'battle-panel-runtime-test' })
function transpile(source, filename) {
  const { outputText, diagnostics } = ts.transpileModule(source, {
    fileName: filename, reportDiagnostics: true,
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS, esModuleInterop: true },
  })
  assert.deepEqual(diagnostics, [], `${filename} must transpile`)
  return outputText
}
const deathUrl = new URL('../src/services/playerDeath.ts', import.meta.url)
const deathCode = transpile(await readFile(deathUrl, 'utf8'), fileURLToPath(deathUrl))
const panelCode = transpile(script.content, fileURLToPath(panelUrl) + '.ts')
const dependencyCode = Object.fromEntries(await Promise.all(
  ['battleChoreography', 'battleSnapshot'].map(async name => {
    const url = new URL(`../src/components/battle/${name}.ts`, import.meta.url)
    return [name, transpile(await readFile(url, 'utf8'), fileURLToPath(url))]
  }),
))
const assetModule = {
  assetUrl: path => '/assets/' + path.replace(/^\/?assets\//, ''),
  vfxAsset: name => '/assets/vfx/' + name + '.png',
}

function execute(code, filename, globals, imports = {}) {
  const exports = {}
  runInNewContext(code, {
    ...globals, exports, module: { exports },
    require(name) {
      assert.ok(Object.hasOwn(imports, name), `Unexpected runtime import: ${name}`)
      return imports[name]
    },
  }, { filename })
  return exports
}

class Clock {
  now = 1000000
  sequence = 0
  executed = 0
  tasks = new Map()
  setTimeout = (callback, delay = 0) => {
    const id = ++this.sequence
    this.tasks.set(id, { callback, at: this.now + Math.max(0, Number(delay) || 0) })
    return id
  }
  clearTimeout = id => { this.tasks.delete(id) }
  async advance(duration) {
    const until = this.now + duration
    await vue.nextTick()
    let iterations = 0
    while (true) {
      const next = [...this.tasks].filter(([, task]) => task.at <= until)
        .sort(([a, x], [b, y]) => x.at - y.at || a - b)[0]
      if (!next) break
      assert.ok(++iterations < 1000, 'timer queue must settle')
      const [id, task] = next
      this.now = task.at
      this.tasks.delete(id)
      this.executed++
      task.callback()
      await vue.nextTick()
    }
    this.now = until
    await vue.nextTick()
  }
}

function eventTarget() {
  const listeners = new Map()
  return {
    addEventListener(type, callback) {
      if (!listeners.has(type)) listeners.set(type, new Set())
      listeners.get(type).add(callback)
    },
    removeEventListener(type, callback) { listeners.get(type)?.delete(callback) },
    dispatch(type) { for (const callback of listeners.get(type) ?? []) callback() },
    listenerCount() { return [...listeners.values()].reduce((sum, entries) => sum + entries.size, 0) },
  }
}

// A renderer host for mounting setup only. It creates no DOM or browser instance.
function hostNode(text = '') { return { text, parent: null, children: [] } }
const renderer = vue.createRenderer({
  createElement: () => hostNode(), createText: hostNode, createComment: hostNode,
  insert(child, parent, anchor = null) {
    if (child.parent) this.remove(child)
    const index = anchor ? parent.children.indexOf(anchor) : -1
    parent.children.splice(index < 0 ? parent.children.length : index, 0, child)
    child.parent = parent
  },
  remove(child) {
    const index = child.parent?.children.indexOf(child) ?? -1
    if (index >= 0) child.parent.children.splice(index, 1)
    child.parent = null
  },
  parentNode: node => node.parent,
  nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1] ?? null,
  setText(node, text) { node.text = text },
  setElementText(node, text) { node.text = text },
  patchProp() {},
})

function turnEvent(overrides = {}) {
  return {
    seq: 1, actor: 'player', target: 'enemy', kind: 'ATTACK', actionCode: 'ATTACK', actionName: '普攻',
    damage: 30, shieldAbsorbed: 0, shieldBroken: false, healHp: 0, restoreMp: 0,
    buffCode: null, fleeSuccess: false, killed: false, ...overrides,
  }
}
function snapshot(overrides = {}) {
  const unit = (unitId, name) => ({
    unitId, name, portrait: '', hp: 100, maxHp: 100, mp: 40, maxMp: 50,
    atk: 30, def: 10, spd: 15, shield: 0, buffs: [],
  })
  return {
    battleId: 'panel-test', revision: 1, status: 'ACTIVE', round: 1, regionCode: 'wild', background: '',
    skills: [], items: [], recentLogs: [], lastTurnEvents: [], rewards: null, updatedAt: 1,
    ...overrides,
    player: { ...unit('player', '道友'), ...overrides.player },
    enemy: { ...unit('enemy', '妖兽'), ...overrides.enemy },
  }
}
const hud = state => Object.fromEntries(['player', 'enemy'].map(side => [side, {
  hp: state[side].hp, mp: state[side].mp, shield: state[side].shield,
  buffs: JSON.parse(JSON.stringify(state[side].buffs)),
}]))

function harness(t, initial = snapshot()) {
  const clock = new Clock()
  const input = {
    snapshot: vue.shallowRef(initial), connection: vue.ref('connected'), error: vue.ref(''),
    isAwaitingTurn: vue.ref(false), isRecovering: vue.ref(false), sessionMissing: vue.ref(false),
  }
  const preferences = vue.reactive({ reduceMotion: false, sound: true })
  const audio = { calls: [], active: new Set(), stops: 0, initialized: 0, disposed: 0 }
  const audioApi = {
    initializePixelAudio() { audio.initialized++; return () => { audio.disposed++; audio.active.clear() } },
    stopPixelAudio() { audio.stops++; audio.active.clear() },
  }
  for (const name of ['playCastChime', 'playSlash', 'playThunder', 'playShieldBlock', 'playHeal', 'playFlee', 'playHitLight', 'playHitHeavy']) {
    audioApi[name] = () => {
      audio.calls.push({ name, at: clock.now })
      audio.active.add(audio.calls.length)
    }
  }
  const media = { ...eventTarget(), matches: false }
  const window = { ...eventTarget(), matchMedia: () => media }
  const document = { ...eventTarget(), activeElement: null, querySelectorAll: () => [] }
  class Element {
    constructor(selector) { this.selector = selector }
    closest(selectors) { return selectors.split(',').some(sel => sel.trim() === this.selector) ? this : null }
  }
  const globals = {
    window, document, Element, HTMLElement: class HTMLElement extends Element {}, Image: class Image {},
    setTimeout: clock.setTimeout, clearTimeout: clock.clearTimeout,
    Date: class extends Date {
      constructor(...args) { super(...(args.length ? args : [clock.now])) }
      static now() { return clock.now }
    },
  }
  const choreography = execute(dependencyCode.battleChoreography, 'battleChoreography.ts', globals, {
    '../../utils/assets': assetModule,
    '../../utils/vfxPreload': { preloadVfx() {} },
  })
  const battleSnapshot = execute(dependencyCode.battleSnapshot, 'battleSnapshot.ts', globals, {
    '../../utils/assets': assetModule,
  })
  const isFinished = vue.computed(() => !!input.snapshot.value && input.snapshot.value.status !== 'ACTIVE')
  const canAct = vue.computed(() => input.connection.value === 'connected' && !isFinished.value
    && !input.isRecovering.value && !input.isAwaitingTurn.value)
  const doses = []
  let options, mounted = true
  const noop = () => true
  const component = execute(panelCode, fileURLToPath(panelUrl), globals, {
    vue,
    '../../utils/assets': assetModule,
    '../../composables/useBattle': { useBattle(value) {
      assert.equal(options, undefined, 'useBattle is invoked once per mount')
      options = value
      vue.onBeforeUnmount(() => { input.connection.value = 'closed' })
      return {
        ...Object.fromEntries(Object.entries(input).map(([key, value]) => [key, vue.readonly(value)])),
        isFinished, canAct, attack: noop, flee: noop, castSkill: noop, useItem: id => doses.push(id), reconnect: noop,
        skillDisabledReason: () => '', itemDisabledReason: () => '',
      }
    } },
    '../../composables/usePreferences': { usePreferences: () => preferences },
    '../../composables/useSceneBackground': { useSceneBackground: source => vue.computed(source) },
    '../../stores/game': { useAuthStore: () => ({ role: 'PLAYER' }) },
    '../../services/playerDeath': execute(deathCode, 'playerDeath.ts', globals, {
      vue, '../components/battle/battleSnapshot': battleSnapshot, './authSession': { clearSession: noop },
    }),
    '../../services/pixelAudio': audioApi,
    './battleChoreography': choreography, './battleSnapshot': battleSnapshot,
    ...Object.fromEntries(['../pixel/PixelPanel.vue', '../pixel/PixelButton.vue', './BattleUnitCard.vue', './BattleVfxLayer.vue']
      .map(name => [name, { render: () => null }])),
  }).default
  component.render = () => null
  const app = renderer.createApp(component, { battleId: initial.battleId, initialSnapshot: initial })
  app.config.errorHandler = error => { throw error }
  app.config.warnHandler = message => assert.fail(message)
  app.mount(hostNode())
  const state = app._instance.setupState
  assert.equal(options.battleId(), initial.battleId)
  assert.equal(audio.initialized, 1, 'real onMounted hook must run')
  const unmount = () => { if (mounted) { mounted = false; app.unmount() } }
  t.after(async () => { unmount(); await vue.nextTick() })
  return {
    clock, input, state, audio, preferences, media, window, document, unmount, doses, Element,
    publish(value, connection = value.status === 'ACTIVE' ? 'connected' : 'closed') {
      // Match useBattle.accept: assign snapshot before notifyFinished closes transport.
      input.snapshot.value = value
      input.connection.value = connection
    },
    calls(name) { return audio.calls.filter(call => call.name === name).length },
  }
}

test('dual recovery occupies the healing slot and remains available with just one missing vital', t => {
  const items = [{ itemId: 8, itemCode: 'elixir_dual_medium', useEffect: { type: 'DUAL_RECOVERY' }, quantity: 2 }]
  const h = harness(t, snapshot({ player: { mp: 50 }, items }))
  const reason = () => h.state.itemReason(h.state.pills[0])
  assert.equal(h.state.pills[0].itemId, 8)
  assert.equal(reason(), '气血与灵力已满')
  h.publish(snapshot({ revision: 2, player: { mp: 10 }, items }))
  assert.equal(reason(), '')
  h.publish(snapshot({ revision: 3, player: { hp: 10, mp: 50 }, items }))
  assert.equal(reason(), '')
})

test('Q/W select the chosen recovery tier, combine split stacks and preserve the E slot', t => {
  const pill = (itemId, itemCode, type, quantity) => ({ itemId, itemCode, useEffect: { type }, quantity })
  const items = [pill(1, 'elixir_hp_small', 'HEAL', 1), pill(2, 'elixir_mp_small', 'RESTORE_MP', 2),
    pill(3, 'elixir_hp_medium', 'HEAL', 0), pill(4, 'elixir_hp_medium', 'HEAL', 4),
    pill(5, 'elixir_mp_medium', 'RESTORE_MP', 5), pill(6, 'elixir_minor_tonic', 'BUFF', 6),
    pill(7, 'elixir_hp_medium', 'HEAL', 3)]
  const h = harness(t, snapshot({ items }))
  const selected = () => Array.from(h.state.pills, item => item?.itemId)
  assert.deepEqual(selected(), [1, 2, 6])
  h.state.switchPotion(0, { target: { value: 'elixir_hp_medium' } })
  h.state.switchPotion(1, { target: { value: 'elixir_mp_medium' } })
  assert.deepEqual(selected(), [4, 5, 6])
  assert.equal(h.state.itemStock(h.state.pills[0]), 7)
  assert.equal(h.state.potionChoices[0].length, 2)
  assert.equal(h.state.itemReason(h.state.pills[0]), '气血已满')
  h.publish(snapshot({ revision: 2, player: { hp: 50, mp: 50 }, items: items.filter(item => item.itemId !== 4) }))
  assert.deepEqual(selected(), [7, 5, 6])
  assert.equal(h.state.itemReason(h.state.pills[1]), '灵力已满')
})

test('the separate pillbox drawer and its trigger both count as inside clicks', async t => {
  const { state, Element } = harness(t)
  const calls = []
  const drawer = {
    scrollIntoView() { calls.push('drawer') },
    querySelector() { return { focus() { calls.push('filter') } } },
  }
  state.panel = { querySelector(selector) {
    if (selector === '.box-drawer') return drawer
    if (selector === '.battle-basic-actions') return { scrollIntoView() { calls.push('actions') } }
  } }
  state.pillboxToggle = { focus() { calls.push('toggle') } }
  state.toggleBox()
  await vue.nextTick()
  assert.deepEqual(calls, ['actions', 'drawer', 'filter'])
  for (const selector of ['.pillbox', '.box-drawer']) {
    state.outsideBox({ target: new Element(selector) })
    assert.equal(state.pillboxOpen, true)
  }
  state.toggleBox()
  await vue.nextTick()
  assert.equal(calls.at(-1), 'toggle')
  state.toggleBox()
  state.outsideBox({ target: new Element('.battle-basic-actions') })
  assert.equal(state.pillboxOpen, false)
})

test('pillbox deduplicates stocked doses, respects restrictions, filters, pins and updates after use', t => {
  const pill = (itemId, itemCode, type, quantity) => ({ itemId, itemCode, quantity, useEffect: { type } })
  const items = [pill(1, 'heal', 'HEAL', 2), pill(2, 'dual', 'DUAL_RECOVERY', 1),
    pill(3, 'buff', 'BUFF', 1), pill(4, 'empty', 'BUFF', 0), pill(5, 'heal', 'HEAL', 1),
    { ...pill(6, 'raid', 'BUFF', 1), usableInBattle: false },
    { ...pill(7, 'heal', 'HEAL', 30), usableInBattle: false }]
  const h = harness(t, snapshot({ player: { mp: 50 }, items }))
  const s = h.state
  s.toggleBox()
  assert.equal(s.stocked.length, 3)
  s.pillFilter = 1
  assert.deepEqual(Array.from(s.boxItems, item => item.itemCode), ['heal', 'dual'])
  assert.equal(s.itemStock(s.boxItems[0]), 3)
  s.takeFromBox(s.boxItems[1])
  assert.equal(s.pillHint, '气血与灵力已满')
  assert.ok(s.pillboxOpen)
  assert.deepEqual(h.doses, [])
  s.pillFilter = 2
  assert.equal(s.boxItems.length, 1)
  s.switchPotion(0, 'buff')
  assert.equal(s.pills[0].itemId, 3)
  s.takeFromBox(s.boxItems[0])
  assert.deepEqual(h.doses, [3])
  assert.equal(s.pillboxOpen, false)
  h.publish(snapshot({ revision: 2, items: items.filter(i => i.itemId !== 3 && i.itemId !== 1) }))
  assert.equal(s.stocked.length, 2)
  assert.equal(s.boxItems.length, 0)
  assert.equal(s.pills[0].itemId, 2) // the first stocked recovery after the pinned buff disappears
  s.pillFilter = 1
  const remaining = s.boxItems.find(i => i.itemCode === 'heal')
  assert.equal(remaining.itemId, 5)
  assert.equal(s.itemStock(remaining), 1)
})

test('the substitute doll keeps a defeat playable even if a stale deletion flag is present', t => {
  const saved = { status: 'DEFEAT', substituteSaved: true, savedHp: 32, player: { hp: 32, maxHp: 207 } }
  const h = harness(t, snapshot({ ...saved, accountDeleted: false }))
  assert.equal(h.state.showResult, true)
  assert.equal(h.state.isDeath, false)
  assert.equal(h.state.resultTitle, '替劫脱险 · 灵偶已碎')
  assert.ok(h.state.resultDescription.includes('32 / 207'))
  h.publish(snapshot({ ...saved, revision: 2, accountDeleted: true }))
  assert.equal(h.state.isDeath, false)
  assert.doesNotMatch(h.state.resultDescription, /永久删除/)
})

test('a fatal tribulation has a distinct ending from a combat death', t => {
  const deathSummary = { cause: 'TRIBULATION', tribulationName: '六道玄雷劫', wavesSurvived: 1, totalWaves: 6 }
  const h = harness(t, snapshot({ status: 'DEFEAT', accountDeleted: true, deathSummary }))
  assert.equal(h.state.showResult, true)
  assert.equal(h.state.tribulationDeath, true)
  assert.equal(h.state.resultTitle, '渡劫陨落')
  assert.match(h.state.resultDescription, /永久删除/)
  h.publish(snapshot({ revision: 2, status: 'DEFEAT', accountDeleted: true, deathSummary: { cause: 'BATTLE' } }))
  assert.equal(h.state.tribulationDeath, false)
  assert.equal(h.state.resultTitle, '道消身陨')
})

for (const scenario of [
  { name: 'victory', status: 'VICTORY', target: 'enemy', connection: 'closed' },
  { name: 'protected defeat', status: 'DEFEAT', target: 'player', connection: 'closed' },
  { name: 'permanent death', status: 'DEFEAT', target: 'player', connection: 'closed', accountDeleted: true },
  { name: '4410 death connection', status: 'DEFEAT', target: 'player', connection: 'dead', accountDeleted: true },
  { name: 'successful flee', status: 'FLED', connection: 'closed' },
]) {
  test(`${scenario.name}: transport closure preserves presentation through result`, async t => {
    const h = harness(t)
    const fleeing = scenario.status === 'FLED'
    const event = fleeing
      ? turnEvent({ kind: 'FLEE', actionCode: 'FLEE', actionName: '逃跑', target: 'player', damage: 0, fleeSuccess: true })
      : turnEvent({ actor: scenario.target === 'player' ? 'enemy' : 'player', target: scenario.target, damage: 100, killed: true })
    const terminal = snapshot({ revision: 2, ...scenario, lastTurnEvents: [event],
      ...(fleeing ? {} : { [scenario.target]: { hp: 0 } }),
    })
    const stops = h.audio.stops
    h.publish(terminal, scenario.connection)
    await h.clock.advance(0)
    assert.equal(h.audio.stops, stops, 'terminal transport closure cannot clear animation/audio')
    assert.equal(h.state.isPresenting, true)
    assert.equal(h.state.showResult, false)
    assert.equal(h.state.playback.phase, 'CAST')
    assert.equal(h.calls('playCastChime'), 1)
    if (!fleeing) assert.equal(h.state.units[scenario.target].hp, 100, 'HUD waits for impact')
    await h.clock.advance(200)
    assert.equal(h.state.playback.phase, 'RELEASE')
    assert.equal(h.calls(fleeing ? 'playFlee' : 'playSlash'), 1)
    await h.clock.advance(240)
    assert.equal(h.state.playback.phase, 'IMPACT')
    assert.equal(h.state.showResult, false)
    assert.ok(h.state.feedback.length > 0, 'impact feedback must run after closure')
    if (!fleeing) {
      assert.equal(h.state.units[scenario.target].hp, 0)
      assert.equal(h.calls('playHitHeavy'), 1)
    }
    await h.clock.advance(285)
    assert.equal(h.state.playback.phase, 'FINISH')
    if (!fleeing) assert.equal(h.state.dying, scenario.target)
    await h.clock.advance(2000)
    assert.equal(h.state.isPresenting, false)
    assert.equal(h.state.showResult, true)
    assert.equal(h.state.playback, null)
    assert.deepEqual(hud(h.state.units), hud(terminal))
    assert.equal(h.clock.tasks.size, 0)
  })
}

for (const at of [0, 440, 2000]) {
  test(`duplicate revision at ${at}ms does not replay or reset HUD`, async t => {
    const h = harness(t)
    const next = snapshot({ revision: 2, enemy: { hp: 70 }, lastTurnEvents: [turnEvent()] })
    h.publish(next)
    await h.clock.advance(at)
    const before = { pending: h.clock.tasks.size, key: h.state.playback?.key, units: hud(h.state.units) }
    h.publish(structuredClone(next))
    await vue.nextTick()
    assert.equal(h.clock.tasks.size, before.pending)
    assert.equal(h.state.playback?.key, before.key)
    assert.deepEqual(hud(h.state.units), before.units)
    await h.clock.advance(10000)
    assert.equal(h.calls('playCastChime'), 1)
    assert.equal(h.calls('playSlash'), 1)
    assert.equal(h.calls('playHitLight'), 1)
    assert.deepEqual(hud(h.state.units), hud(next))
    assert.equal(h.state.isPresenting, false)
    assert.equal(h.clock.tasks.size, 0)
  })
}

test('mounting a recovered snapshot with old events updates HUD without replay', async t => {
  const recovered = snapshot({ revision: 8, player: { hp: 63, mp: 12, shield: 9 }, enemy: { hp: 41 }, lastTurnEvents: [turnEvent()] })
  const h = harness(t, recovered)
  await h.clock.advance(10000)
  assert.deepEqual(hud(h.state.units), hud(recovered))
  assert.equal(h.state.isPresenting, false)
  assert.equal(h.state.playback, null)
  assert.equal(h.audio.calls.length, 0)
  assert.equal(h.clock.tasks.size, 0)
})

for (const revision of [2, 8]) {
  test(`recovery at revision ${revision} cancels playback and reconciles HP/MP/shield/buffs`, async t => {
    const h = harness(t)
    h.publish(snapshot({ revision: 2, enemy: { hp: 70 }, lastTurnEvents: [turnEvent()] }))
    await h.clock.advance(440)
    assert.ok(h.state.feedback.length > 0)
    h.input.isRecovering.value = true
    const calls = h.audio.calls.length
    const recovered = snapshot({ revision,
      player: { hp: 63, mp: 12, shield: 9, buffs: [{ code: 'shield', name: '护体' }] },
      enemy: { hp: 41, mp: 7, shield: 3 }, lastTurnEvents: [turnEvent()],
    })
    h.input.snapshot.value = recovered
    assert.deepEqual(hud(h.state.units), hud(recovered), 'recovery must reconcile even when the revision guard would skip playback')
    assert.equal(h.state.isPresenting, false)
    assert.equal(h.state.playback, null)
    assert.equal(h.state.feedback.length, 0)
    assert.equal(h.clock.tasks.size, 0)
    assert.equal(h.audio.active.size, 0)
    h.input.isRecovering.value = false
    await h.clock.advance(10000)
    assert.equal(h.audio.calls.length, calls, 'retained lastTurnEvents cannot replay after recovery')
    assert.deepEqual(hud(h.state.units), hud(recovered))
  })
}

for (const at of [0, 440]) {
  test(`unmount at ${at}ms cancels delayed phases, feedback, audio, and listeners`, async t => {
    const h = harness(t)
    h.publish(snapshot({ revision: 2, enemy: { hp: 70 }, lastTurnEvents: [turnEvent()] }))
    await h.clock.advance(at)
    assert.ok(h.clock.tasks.size > 0)
    assert.ok(h.audio.active.size > 0)
    assert.equal(h.window.listenerCount() + h.document.listenerCount() + h.media.listenerCount(), 3)
    const stops = h.audio.stops
    h.unmount()
    await vue.nextTick()
    assert.equal(h.audio.stops, stops + 1)
    assert.equal(h.audio.disposed, 1)
    assert.equal(h.audio.active.size, 0)
    assert.equal(h.clock.tasks.size, 0)
    assert.equal(h.window.listenerCount() + h.document.listenerCount() + h.media.listenerCount(), 0)
    assert.equal(h.state.playback, null)
    assert.equal(h.state.feedback.length, 0)
    const executed = h.clock.executed, calls = h.audio.calls.length, units = hud(h.state.units)
    h.input.snapshot.value = snapshot({ revision: 3, player: { hp: 15 }, lastTurnEvents: [turnEvent()] })
    h.input.isRecovering.value = true
    h.preferences.reduceMotion = true
    await h.clock.advance(10000)
    assert.equal(h.clock.executed, executed, 'no delayed callback survives unmount')
    assert.equal(h.audio.calls.length, calls, 'no audio can restart after unmount')
    assert.equal(h.audio.stops, stops + 1, 'component watchers must also be disposed')
    assert.deepEqual(hud(h.state.units), units)
    assert.equal(h.clock.tasks.size, 0)
  })
}

for (const source of ['preferences', 'system']) {
  test(`enabling reduced motion mid-playback via ${source} reconciles and cancels remaining work`, async t => {
    const h = harness(t)
    const terminal = snapshot({ revision: 2, status: 'VICTORY', enemy: { hp: 0 }, lastTurnEvents: [turnEvent({ damage: 100, killed: true })] })
    h.publish(terminal)
    await h.clock.advance(200)
    const calls = h.audio.calls.length
    if (source === 'preferences') h.preferences.reduceMotion = true
    else { h.media.matches = true; h.media.dispatch('change') }
    await vue.nextTick()
    assert.equal(h.state.reducedMotion, true)
    assert.equal(h.state.isPresenting, false)
    assert.equal(h.state.showResult, true)
    assert.deepEqual(hud(h.state.units), hud(terminal))
    assert.equal(h.clock.tasks.size, 0)
    assert.equal(h.audio.active.size, 0)
    await h.clock.advance(10000)
    assert.equal(h.audio.calls.length, calls)
  })
}

test('dodge and critical counterattack keep four phases, cues, audio and authoritative HP', async t => {
  const h = harness(t)
  h.publish(snapshot({ revision: 2, player: { hp: 55 }, lastTurnEvents: [
    turnEvent({ dodged: true, damage: 0 }),
    turnEvent({ seq: 2, actor: 'enemy', target: 'player', actionCode: 'ENEMY_ATTACK', crit: true, damage: 45 }),
  ] }))
  for (const [duration, phase] of [[0, 'CAST'], [200, 'RELEASE'], [240, 'IMPACT']]) {
    await h.clock.advance(duration)
    assert.equal(h.state.playback.phase, phase)
  }
  assert.equal(h.state.dodging, 'enemy')
  assert.equal(h.state.playback.hitStop, false)
  assert.equal(h.state.feedback[0].label, '闪避')
  assert.equal(h.state.arenaShake, '')
  assert.equal(h.calls('playSlash'), 1)
  assert.equal(h.calls('playHitLight') + h.calls('playHitHeavy'), 0)
  await h.clock.advance(285)
  assert.equal(h.state.playback.phase, 'FINISH')
  assert.equal(h.state.dodging, null)
  await h.clock.advance(160 + 440)
  assert.equal(h.state.playback.phase, 'IMPACT')
  assert.equal(h.state.playback.hitStop, true)
  assert.equal(h.state.arenaShake, 'shake-heavy')
  assert.equal(h.state.feedback.at(-1).label, '会心 -45')
  assert.equal(h.state.units.player.hp, 55)
  assert.equal(h.calls('playHitHeavy'), 1)
  assert.equal(h.calls('playHitLight'), 0)
  await h.clock.advance(2000)
  assert.equal(h.state.isPresenting, false)
  assert.equal(h.clock.tasks.size, 0)
})

test('reduced motion shows dodge and critical labels without afterimage, flash or shake', async t => {
  const h = harness(t)
  h.preferences.reduceMotion = true
  await vue.nextTick()
  h.publish(snapshot({ revision: 2, enemy: { hp: 70 }, lastTurnEvents: [
    turnEvent({ actor: 'enemy', target: 'player', actionCode: 'ENEMY_ATTACK', damage: 0, dodged: true }),
    turnEvent({ seq: 2, crit: true }),
  ] }))
  await h.clock.advance(0)
  assert.equal(h.state.feedback[0].label, '闪避')
  assert.equal(h.state.dodging, null)
  await h.clock.advance(180)
  assert.equal(h.state.feedback.at(-1).label, '会心 -30')
  assert.equal(h.state.arenaShake, '')
  assert.equal(h.state.hitFlash, false)
  assert.equal(h.state.playback.hitStop, false)
  assert.equal(h.calls('playHitHeavy'), 1)
})

test('each new combat pill is classified, selectable in all three slots and sent with its own item ID', async t => {
  const catalog = JSON.parse(await readFile(new URL('../../server/src/main/resources/game-data/items.json', import.meta.url)))
  const items = catalog.slice(127).filter(i => i.category === 'ELIXIR')
    .map((item, id) => ({ ...item, itemId: id + 1, itemCode: item.code, quantity: 1 }))
  const h = harness(t, snapshot({ player: { hp: 33, mp: 20 }, items }))
  const s = h.state
  assert.equal(s.boxItems.length, 72)
  for (const [filter, count] of [[1, 30], [2, 42]]) {
    s.pillFilter = filter
    assert.equal(s.boxItems.length, count)
    for (const item of s.boxItems) {
      assert.equal(['HEAL', 'RESTORE_MP', 'DUAL_RECOVERY'].includes(item.useEffect.type), filter === 1)
      for (const index of [0, 1, 2]) {
        s.switchPotion(index, item.itemCode)
        assert.equal(s.pills[index].itemId, item.itemId)
      }
      s.takeFromBox(item)
      assert.equal(h.doses.at(-1), item.itemId)
    }
  }
  assert.equal(new Set(h.doses).size, 72)
})
