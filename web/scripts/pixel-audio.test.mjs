import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
import ts from 'typescript'
import * as vue from 'vue'

// Run directly: node web/scripts/pixel-audio.test.mjs
const filename = new URL('../src/services/pixelAudio.ts', import.meta.url)
const source = await readFile(filename, 'utf8')
const { outputText, diagnostics } = ts.transpileModule(source, {
  fileName: filename.pathname,
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  reportDiagnostics: true,
})
assert.deepEqual(diagnostics, [], 'pixelAudio.ts must transpile without diagnostics')

const effects = [
  { name: 'playSlash', types: ['noise'], duration: .09 },
  { name: 'playCastChime', types: ['triangle', 'triangle'], duration: .12 },
  { name: 'playHitLight', types: ['square', 'noise'], duration: .07 },
  { name: 'playHitHeavy', types: ['square', 'noise'], duration: .14 },
  { name: 'playThunder', types: ['noise', 'sawtooth'], duration: .26 },
  { name: 'playShieldBlock', types: ['sine', 'sine'], duration: .13 },
  { name: 'playHeal', types: Array(5).fill('triangle'), duration: .18 },
  { name: 'playFlee', types: ['noise'], duration: .14 },
]
const playAll = api => effects.forEach(({ name }) => api[name]())
const approximately = (actual, expected) => assert.ok(Math.abs(actual - expected) < 1e-8, `${actual} should equal ${expected}`)

class MockAudioParam {
  events = []
  record(method, value, time) {
    assert.ok(Number.isFinite(value))
    assert.ok(Number.isFinite(time) && time >= 0)
    if (method === 'exponential') assert.ok(value > 0, 'exponential ramps need positive targets')
    this.events.push({ method, value, time })
  }
  setValueAtTime(value, time) { this.record('set', value, time) }
  linearRampToValueAtTime(value, time) { this.record('linear', value, time) }
  exponentialRampToValueAtTime(value, time) { this.record('exponential', value, time) }
}

class MockAudioNode {
  connections = []
  disconnects = 0
  connect(node) { this.connections.push(node); return node }
  disconnect() { this.disconnects++; this.connections = [] }
}

class MockAudioSource extends MockAudioNode {
  frequency = new MockAudioParam()
  stops = []
  onended = null
  constructor(type) { super(); this.type = type }
  start(time = 0) {
    assert.equal(this.startedAt, undefined, 'sources can start only once')
    assert.ok(Number.isFinite(time) && time >= 0)
    this.startedAt = time
  }
  stop(time = 0) {
    assert.notEqual(this.startedAt, undefined, 'source must start before stopping')
    assert.ok(Number.isFinite(time) && time >= 0)
    this.stops.push(time)
    // A scheduled stop does not synchronously dispatch an ended event.
  }
  finish() { this.onended?.() }
}

function harness(t, sound = false) {
  const preferences = vue.reactive({ sound })
  const contexts = [], listeners = [], added = [], removed = [], disposers = []
  const metrics = { watches: 0, watchRuns: 0 }
  class MockAudioContext {
    state = 'suspended'
    currentTime = 10
    sampleRate = 48000
    destination = new MockAudioNode()
    nodes = []
    sources = []
    buffers = []
    resumes = 0
    closes = 0
    constructor() { contexts.push(this) }
    resume() { this.resumes++; this.state = 'running'; return Promise.resolve() }
    close() { this.closes++; this.state = 'closed'; return Promise.resolve() }
    createGain() {
      const node = new MockAudioNode(); node.gain = new MockAudioParam()
      this.nodes.push(node); return node
    }
    createBiquadFilter() {
      const node = new MockAudioNode(); node.frequency = new MockAudioParam(); node.Q = { value: 1 }
      this.nodes.push(node); return node
    }
    makeSource(type) {
      const node = new MockAudioSource(type)
      this.sources.push(node); this.nodes.push(node); return node
    }
    createOscillator() { return this.makeSource('sine') }
    createBufferSource() { return this.makeSource('noise') }
    createBuffer(channels, length, sampleRate) {
      assert.equal(channels, 1)
      assert.equal(sampleRate, this.sampleRate)
      const data = new Float32Array(length)
      const buffer = { length, sampleRate, getChannelData: channel => { assert.equal(channel, 0); return data } }
      this.buffers.push(buffer); return buffer
    }
  }
  const sandbox = {
    exports: {}, AudioContext: MockAudioContext,
    require(name) {
      if (name === '../composables/usePreferences') return { usePreferences: () => preferences }
      if (name === 'vue') return {
        ...vue,
        watch(getter, callback, options) {
          metrics.watches++
          return vue.watch(getter, (...args) => { metrics.watchRuns++; callback(...args) }, options)
        },
      }
      throw new Error(`Unexpected module: ${name}`)
    },
    document: {
      addEventListener(type, callback, capture) {
        const entry = { type, callback, capture }
        assert.ok(!listeners.some(listener => listener.type === type && listener.callback === callback && listener.capture === capture))
        listeners.push(entry); added.push(entry)
      },
      removeEventListener(type, callback, capture) {
        const index = listeners.findIndex(listener => listener.type === type && listener.callback === callback && listener.capture === capture)
        assert.notEqual(index, -1, 'cleanup removes the original listener with matching capture')
        removed.push(listeners.splice(index, 1)[0])
      },
    },
  }
  runInNewContext(outputText, sandbox, { filename: filename.pathname })
  const api = sandbox.exports
  t.after(() => disposers.reverse().forEach(dispose => dispose()))
  return {
    api, sandbox, preferences, contexts, listeners, added, removed, metrics,
    mount() { const dispose = api.initializePixelAudio(); disposers.push(dispose); return dispose },
    dispatch(type, isTrusted = true) {
      for (const listener of [...listeners]) if (listener.type === type) listener.callback({ type, isTrusted })
    },
  }
}

test('exports exactly the eight effects and the two lifecycle functions', t => {
  const { api } = harness(t)
  assert.deepEqual(Object.keys(api).sort(), [...effects.map(effect => effect.name), 'initializePixelAudio', 'stopPixelAudio'].sort())
})

test('mount and playback stay lazy; sound off prevents creation even on trusted input', t => {
  const h = harness(t)
  assert.doesNotThrow(() => h.api.stopPixelAudio())
  h.mount()
  assert.equal(h.contexts.length, 0)
  assert.deepEqual(h.listeners.map(listener => [listener.type, listener.capture]), [['click', true], ['keydown', true]])
  playAll(h.api); h.dispatch('click'); h.dispatch('keydown')
  assert.equal(h.contexts.length, 0)
  h.preferences.sound = true
  playAll(h.api)
  assert.equal(h.contexts.length, 0, 'playback cannot create a context without a gesture')
})

test('untrusted clicks and keys cannot create or resume audio', t => {
  const h = harness(t, true)
  h.mount()
  h.dispatch('click', false); h.dispatch('keydown', false)
  assert.equal(h.contexts.length, 0)
  h.dispatch('keydown')
  const context = h.contexts[0]
  assert.equal(context.resumes, 1)
  assert.equal(context.sources.length, 0, 'unlock alone makes no sound')
  context.state = 'suspended'
  h.dispatch('click', false); h.dispatch('keydown', false); playAll(h.api)
  assert.equal(context.resumes, 1)
  assert.equal(context.sources.length, 0)
  h.dispatch('click')
  assert.equal(context.resumes, 2)
  assert.equal(h.contexts.length, 1)
})

for (const { name, types, duration } of effects) {
  test(`${name} connects and schedules its voices and gain envelopes`, t => {
    const h = harness(t, true)
    h.mount(); h.dispatch('click'); h.api[name]()
    const context = h.contexts[0]
    assert.deepEqual(context.sources.map(voice => voice.type), types)
    for (const voice of context.sources) {
      assert.ok(voice.startedAt >= context.currentTime)
      assert.equal(voice.stops.length, 1)
      assert.ok(voice.stops[0] > voice.startedAt)
      const [filter] = voice.connections, [gain] = filter.connections
      assert.deepEqual(gain.connections, [context.destination])
      const [initial, attack, decay] = gain.gain.events
      assert.equal(initial.method, 'set'); assert.ok(initial.value > 0)
      approximately(initial.time, voice.startedAt)
      assert.equal(attack.method, 'linear'); assert.ok(attack.value > initial.value)
      assert.ok(attack.time > voice.startedAt && attack.time < voice.stops[0])
      assert.equal(decay.method, 'exponential'); assert.ok(decay.value < attack.value)
      approximately(decay.time, voice.stops[0])
      if (voice.type === 'noise') {
        assert.ok(voice.buffer.length / context.sampleRate >= voice.stops[0] - voice.startedAt)
        assert.equal(filter.frequency.events.at(-1).method, 'exponential')
      }
    }
    approximately(Math.max(...context.sources.map(voice => voice.stops[0])) - context.currentTime, duration)
    if (name === 'playCastChime' || name === 'playHeal') {
      for (let i = 1; i < context.sources.length; i++) {
        assert.ok(context.sources[i].startedAt > context.sources[i - 1].startedAt, 'ascending notes are scheduled apart')
        assert.ok(context.sources[i].frequency.events[0].value > context.sources[i - 1].frequency.events[0].value)
      }
    }
  })
}

test('sound off synchronously stops current and future voices and blocks every effect', t => {
  const h = harness(t, true)
  h.mount(); h.dispatch('click'); playAll(h.api)
  const context = h.contexts[0]
  assert.equal(context.sources.length, 17)
  assert.equal(context.buffers.length, 1, 'noise voices reuse one buffer')
  assert.ok(context.sources.some(voice => voice.startedAt > context.currentTime))
  h.preferences.sound = false
  for (const voice of context.sources) { assert.equal(voice.stops.at(-1), 0); assert.equal(voice.disconnects, 1) }
  assert.ok(context.nodes.every(node => node.disconnects === 1))
  const nodes = context.nodes.length
  for (const disabled of [false, 1, 'true']) {
    h.preferences.sound = disabled
    playAll(h.api); h.dispatch('click'); h.dispatch('keydown')
  }
  assert.equal(context.nodes.length, nodes)
  assert.equal(h.contexts.length, 1)
  assert.equal(context.resumes, 1)
  assert.equal(context.closes, 0)
})

test('stop cancels scheduled notes while preserving input, mute watch and later playback', t => {
  const h = harness(t, true)
  h.mount(); h.dispatch('click'); h.api.playHeal()
  const context = h.contexts[0]
  h.api.stopPixelAudio(); h.api.stopPixelAudio()
  assert.ok(context.sources.every(voice => voice.stops.length === 2 && voice.stops.at(-1) === 0))
  assert.ok(context.nodes.every(node => node.disconnects === 1))
  assert.equal(h.listeners.length, 2)
  assert.equal(context.closes, 0)
  context.state = 'suspended'; h.dispatch('keydown'); h.api.playSlash()
  assert.equal(context.resumes, 2)
  assert.equal(context.sources.length, 6)
  h.preferences.sound = false
  assert.equal(context.sources.at(-1).disconnects, 1, 'mute watch survives stop')
  h.preferences.sound = true; h.api.playFlee()
  assert.equal(context.sources.length, 7)
  assert.equal(h.contexts.length, 1)
})

test('cleanup stops voices, removes listeners and watch, closes once and permits remount', t => {
  const h = harness(t, true)
  const dispose = h.mount()
  h.dispatch('click'); h.api.playHeal()
  const first = h.contexts[0]
  dispose(); dispose()
  assert.equal(h.listeners.length, 0)
  assert.deepEqual(h.removed.map(listener => listener.type), ['click', 'keydown'])
  assert.equal(first.closes, 1)
  assert.ok(first.sources.every(voice => voice.stops.at(-1) === 0 && voice.disconnects === 1))
  assert.ok(first.nodes.every(node => node.disconnects === 1))
  const watchRuns = h.metrics.watchRuns
  h.preferences.sound = false; h.preferences.sound = true
  assert.equal(h.metrics.watchRuns, watchRuns, 'disposed watch never reacts again')
  playAll(h.api)
  h.added[0].callback({ isTrusted: true })
  assert.equal(h.contexts.length, 1)
  assert.equal(first.sources.length, 5)
  const disposeAgain = h.mount()
  assert.equal(h.metrics.watches, 2)
  assert.equal(h.listeners.length, 2)
  assert.equal(h.contexts.length, 1, 'remount remains lazy')
  dispose()
  assert.equal(h.listeners.length, 2, 'old cleanup cannot tear down the new mount')
  h.dispatch('keydown'); h.api.playFlee()
  const second = h.contexts[1]
  assert.equal(second.sources.length, 1)
  assert.notEqual(second.buffers[0], first.buffers[0], 'closed context buffers are released')
  h.preferences.sound = false
  assert.equal(second.sources[0].disconnects, 1, 'remount installs a working watch')
  disposeAgain()
  assert.equal(second.closes, 1)
  assert.equal(h.listeners.length, 0)
})

test('shared mounts keep one listener set and watch until their final cleanup', t => {
  const h = harness(t, true)
  const parent = vue.effectScope()
  const disposeFirst = parent.run(() => h.mount()), disposeLast = h.mount()
  parent.stop()
  assert.equal(h.metrics.watches, 1)
  assert.equal(h.listeners.length, 2)
  h.dispatch('click'); h.api.playSlash()
  const context = h.contexts[0]
  disposeFirst(); disposeFirst()
  assert.equal(context.closes, 0)
  assert.equal(h.listeners.length, 2)
  h.preferences.sound = false
  assert.equal(context.sources[0].disconnects, 1, 'watch outlives the first mount and its scope')
  h.preferences.sound = true; h.api.playHitLight()
  disposeLast()
  assert.equal(context.closes, 1)
  assert.equal(h.listeners.length, 0)
})

test('naturally ended voices disconnect and are not stopped or disconnected twice', t => {
  const h = harness(t, true)
  h.mount(); h.dispatch('click'); h.api.playSlash()
  const context = h.contexts[0], voice = context.sources[0]
  voice.finish()
  assert.equal(voice.onended, null)
  assert.ok(context.nodes.every(node => node.disconnects === 1))
  h.api.stopPixelAudio()
  assert.equal(voice.stops.length, 1)
  assert.ok(context.nodes.every(node => node.disconnects === 1))
})

test('unavailable audio and rejected resume/close never escape into combat', async t => {
  const h = harness(t, true)
  const dispose = h.mount()
  const Constructor = h.sandbox.AudioContext
  h.sandbox.AudioContext = undefined
  assert.doesNotThrow(() => h.dispatch('click'))
  playAll(h.api)
  assert.equal(h.contexts.length, 0)
  h.sandbox.AudioContext = Constructor
  h.dispatch('keydown')
  const context = h.contexts[0]
  context.state = 'suspended'
  context.resume = () => Promise.reject(new Error('audio denied'))
  assert.doesNotThrow(() => h.dispatch('click'))
  await Promise.resolve()
  playAll(h.api)
  assert.equal(context.sources.length, 0)
  context.close = () => Promise.reject(new Error('context unavailable'))
  assert.doesNotThrow(dispose)
  await Promise.resolve()
  assert.equal(h.listeners.length, 0)
})
