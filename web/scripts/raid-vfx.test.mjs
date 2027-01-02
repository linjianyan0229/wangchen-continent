import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { runInNewContext } from 'node:vm'
import { compileScript, compileStyle, parse } from '@vue/compiler-sfc'
import postcss from 'postcss'
import ts from 'typescript'
import * as vue from 'vue'
import { harness } from './asset-harness.mjs'

const flush = () => new Promise(setImmediate)
const bosses = JSON.parse(await readFile(new URL('../../server/src/main/resources/game-data/bosses.json', import.meta.url)))
const ultimates = bosses.flatMap(b => b.skills.map(s => s.vfxCode)).filter(Boolean)
const spark = 'vfx_hit_spark'
const warning = 'vfx_boss_warning_sigil'
const revive = 'vfx_revive_pillar'

test('all 64 registered frames use unique mapped CDN images and safe code lookups', () => {
  const a = harness(), codes = a.allVfxCodes()
  assert.equal(codes.length, 64)
  assert.equal(new Set(codes.map(a.vfxAsset)).size, 64)
  for (const code of codes) {
    assert.ok(a.hasVfxAsset(code) && a.hasVfxAsset(code + '.png'))
    assert.match(a.CDN_TO_LOCAL_KEY.get(a.vfxAsset(code)), /^vfx\/.+\.png$/)
  }
  for (const code of ['vfx_missing', 'toString', '__proto__', '', 'vfx_hit_spark.png.png']) {
    assert.equal(a.hasVfxAsset(code), false)
  }
})

test('raid choreography places direct frames and action phases on the correct side', () => {
  const { resolveRaidVfx } = harness().load('components/battle/battleChoreography')
  const frames = code => resolveRaidVfx(code).map(f => (f.ally ? 'ally:' : 'boss:') + f.frame).join(',')
  assert.equal(ultimates.length, 12)
  assert.ok(bosses.every(boss => boss.skills.some(skill => skill.telegraph && skill.vfxCode)),
    'Every secret realm boss has a telegraphed skill with a registered effect')
  for (const frame of [...ultimates, warning]) assert.equal(frames(frame), 'boss:' + frame)
  for (const frame of [revive, 'vfx_lotus_rain_team', 'vfx_xuanwu_array_team', 'vfx_elixir_great_heal', 'vfx_shield_block']) {
    assert.equal(frames(frame), 'ally:' + frame)
  }
  for (const code of ['vfx_boss_missing', 'toString', 'skill_missing']) assert.equal(frames(code), 'boss:' + spark)
  assert.equal(frames('skill_thunder'), 'ally:vfx_thunder_cast,boss:vfx_thunder_release,boss:vfx_thunder_impact,boss:vfx_thunder_end')
  assert.equal(frames('skill_qi_shield'), 'ally:vfx_shield_cast,ally:vfx_shield_aura')
})

test('camp collection includes the core, boss skills and every learned action phase exactly once', () => {
  const a = harness()
  const { collectRaidVfxCodes } = a.load('components/battle/battleChoreography')
  const core = collectRaidVfxCodes()
  assert.equal(core.length, 20)
  const frames = collectRaidVfxCodes([...ultimates, '', 'vfx_missing'], ['skill_thunder', 'skill_thunder', 'elixir_dual_medium', 'unknown'])
  assert.equal(new Set(frames).size, frames.length)
  assert.ok(frames.every(a.hasVfxAsset))
  for (const name of [...ultimates, warning, spark, revive, 'vfx_lotus_rain_team', 'vfx_xuanwu_array_team',
    'vfx_elixir_great_heal', 'vfx_elixir_great_mana', 'vfx_shield_end',
    'vfx_thunder_cast', 'vfx_thunder_release', 'vfx_thunder_impact', 'vfx_thunder_end']) {
    assert.ok(frames.includes(name), name)
  }
})

test('overlapping requests share the same probe and wait for local fallback decode after a CDN timeout', async () => {
  const a = harness(), v = a.load('utils/vfxPreload')
  const first = v.ensureVfxReady(revive), batch = v.preloadVfx([revive, revive + '.png'])
  assert.equal(a.probes.length, 1)
  a.advance(5000)
  await flush()
  assert.equal(a.probes.length, 2)
  const local = a.probes[1]
  assert.match(local.src, /\/assets\/vfx\//)
  let decode
  local.decode = () => new Promise(resolve => { decode = resolve })
  const loaded = local.onload()
  await flush()
  assert.equal(v.isVfxReady(revive), false)
  decode()
  await loaded
  await batch
  const url = new URL(local.src).pathname
  assert.equal(await first, url)
  assert.equal(v.isVfxReady(revive), true)
  assert.equal(v.resolvedVfxUrl(revive), url)
  assert.equal(await v.ensureVfxReady(revive), url)
  assert.equal(a.probes.length, 2)
})

test('four shared slots bound concurrent requests and later frames bypass an open CDN circuit', async () => {
  const a = harness(), v = a.load('utils/vfxPreload'), codes = a.allVfxCodes()
  const batch = Promise.all([v.preloadVfx(codes.slice(0, 40)), v.preloadVfx(codes.slice(12))])
  let seen = 0, failures = 0, peak = 0
  while (seen < a.probes.length) {
    const wave = a.probes.slice(seen)
    peak = Math.max(peak, wave.length)
    seen += wave.length
    for (const image of wave) {
      if (image.src.startsWith('https:')) { failures++; image.onerror() }
      else image.onload()
    }
    await flush()
  }
  await batch
  assert.equal(peak, 4)
  assert.ok(failures >= 5 && failures <= 8, 'only requests already in flight may exceed five')
  assert.equal(seen, 64 + failures)
  assert.ok(codes.every(code => v.isVfxReady(code) && v.resolvedVfxUrl(code).startsWith('/assets/vfx/')))
})

test('an open circuit preserves already decoded CDN frames and sends fresh probes to local assets', async () => {
  const a = harness(), v = a.load('utils/vfxPreload')
  const warmed = v.ensureVfxReady(spark), source = a.probes[0].src
  a.probes[0].onload()
  await warmed
  for (const code of a.allVfxCodes().filter(code => ![spark, warning].includes(code)).slice(0, 5)) {
    a.resolveAssetFallback(a.vfxAsset(code))
  }
  assert.ok(a.vfxAsset(spark).startsWith('/assets/vfx/'))
  assert.equal(v.resolvedVfxUrl(spark), source)
  assert.equal(v.isVfxReady(spark), true)
  assert.equal(await v.ensureVfxReady(spark), source)
  assert.equal(a.probes.length, 1)
  const stop = a.installAssetFallback()
  const rendered = a.image(source)
  assert.equal(rendered.src, source)
  assert.equal(a.signal('error', rendered), true)
  assert.equal(new URL(rendered.src).pathname, v.resolvedVfxUrl(spark))
  assert.equal(v.isVfxReady(spark), false)
  stop()
  const fresh = v.ensureVfxReady(warning)
  assert.match(a.probes[1].src, /\/assets\/vfx\//)
  a.probes[1].onload()
  assert.equal(await fresh, a.vfxAsset(warning))
})

test('serial preloads handle unknown codes, decode rejection and a missing local file without poisoning retries', async () => {
  const a = harness(), v = a.load('utils/vfxPreload')
  const batch = v.preloadVfx(['vfx_no_such_frame', spark, warning], 1)
  assert.equal(a.probes.length, 1)
  assert.equal(a.probes[0].src, a.vfxAsset(spark))
  a.probes[0].decode = async () => { throw new Error('decode unsupported') }
  a.probes[0].onload()
  await flush()
  assert.equal(v.isVfxReady(spark), true)
  a.probes[1].onerror()
  await flush()
  a.probes[2].onerror()
  await batch
  assert.equal(v.isVfxReady(warning), false)
  const retry = v.ensureVfxReady(warning)
  assert.equal(a.probes[3].src, a.probes[2].src)
  a.probes[3].onload()
  await retry
  assert.equal(v.isVfxReady(warning), true)
})

test('the raid layer retains an opacity-only completion animation under the global motion reset', async () => {
  const file = 'RaidVfxLayer.vue'
  const sfc = parse(await readFile(new URL('../src/components/battle/' + file, import.meta.url), 'utf8'), { filename: file })
  const { code, errors } = compileStyle({ source: sfc.descriptor.styles[0].content, id: 'data-v-raid', filename: file, scoped: true })
  assert.deepEqual(errors, [])
  const css = postcss.parse(code)
  const cues = []
  css.walkDecls('animation', decl => {
    if (decl.value.startsWith('vfx-static')) {
      assert.ok(decl.important)
      cues.push(decl.parent.parent.params ?? 'preference')
    }
  })
  assert.deepEqual(cues.sort(), ['(prefers-reduced-motion: reduce)', 'preference'])
  const properties = new Set()
  css.walkAtRules('keyframes', rule => {
    if (rule.params.startsWith('vfx-static')) rule.walkDecls(decl => properties.add(decl.prop))
  })
  assert.deepEqual([...properties], ['opacity'])
})

// Exercise the real script setup, watchers and lifecycle with a lightweight Vue host.
const filename = 'RaidBattlePanel.vue'
const source = await readFile(new URL('../src/components/' + filename, import.meta.url), 'utf8')
const script = compileScript(parse(source, { filename }).descriptor, { id: 'raid-panel-test' })
const { outputText } = ts.transpileModule(script.content, {
  compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
})
function mountPanel(t, effects) {
  const a = harness(), exports = {}
  const raid = vue.reactive({ raidId: 'test', round: 1, status: 'ACTIVE', revision: 1, effects,
    serverTime: Date.now(), roundDeadlineAt: Date.now() + 25000, members: [{ playerId: 1 }] })
  const imports = {
    vue, '../utils/assets': a, '../utils/vfxPreload': a.load('utils/vfxPreload'),
    './battle/battleChoreography': a.load('components/battle/battleChoreography'),
    '../services/authSession': { tabStorage: { getItem() {}, setItem() {} } },
    '../services/gameSocket': { gameSocket: { status: vue.ref('connected'), subscribe() {} } },
    '../stores/game': { useGameDataStore: () => ({}), usePlayerStore: () => ({ player: { id: 1 } }) },
    '../stores/raid': { useRaidStore: () => ({}) },
    '../composables/usePreferences': { usePreferences: () => ({}), sceneVideoEnabled: vue.ref(true) },
    '../composables/useSceneBackground': { useSceneBackground: () => vue.ref('') },
    '../utils/spiritRoots': {}, './pixel/PixelModal.vue': {}, './battle/RaidVfxLayer.vue': {},
  }
  runInNewContext(outputText, { exports, require: id => imports[id],
    setTimeout, clearTimeout, setInterval, clearInterval, document: { addEventListener() {}, removeEventListener() {} },
  }, { filename })
  const renderer = vue.createRenderer({ createComment: () => ({}), insert() {}, remove() {} })
  const app = renderer.createApp({ ...exports.default, render: () => null }, { raid })
  app.mount({})
  t.after(() => app.unmount())
  return { a, raid, state: app._instance.setupState }
}

test('the global CDN handler gets the first error, then the raid tries a spark at most once', t => {
  const { a, state } = mountPanel(t, [revive])
  const stop = a.installAssetFallback()
  t.after(stop)
  const fx = state.frames[0], image = a.image(a.vfxAsset(revive))
  const fail = () => {
    if (!a.signal('error', image)) state.onFrameError({ currentTarget: image }, fx)
  }
  fail()
  assert.match(image.src, /\/assets\/vfx\//)
  assert.equal(image.dataset.vfxFallback, undefined)
  assert.equal(fx.frame, revive)
  fail()
  assert.equal(image.dataset.vfxFallback, 'true')
  assert.equal(fx.frame, spark)
  assert.equal(fx.url, a.vfxAsset(spark))
  assert.equal(state.frames.length, 1)
  fail()
  assert.equal(state.frames.length, 0)
})

test('unrelated snapshots retain the batch, empty rounds keep visible frames but discard late ones', async t => {
  const { a, state, raid } = mountPanel(t, [revive, ...ultimates.slice(0, 1)])
  const [first, late] = state.frames
  assert.equal(state.allyFrames[0], first)
  assert.equal(state.bossFrames[0], late)
  assert.equal(state.allyFrames.length + state.bossFrames.length, state.frames.length)
  assert.equal(state.intro, true)
  assert.equal(state.locked, false)
  a.probes[0].onload()
  a.probes[1].onload()
  await flush()
  assert.equal(first.url, a.vfxAsset(revive))
  assert.equal(late.url, '')
  const img = a.image(a.vfxAsset(revive))
  a.signal('load', img)
  await state.onFrameLoad({ currentTarget: img }, first)
  assert.ok(first.loaded && state.intro)
  state.intro = false
  raid.revision++
  raid.members[0].actionSubmitted = true
  raid.effects = [...raid.effects]
  await vue.nextTick()
  assert.equal(state.frames[0], first)
  raid.round++
  raid.effects = []
  await vue.nextTick()
  a.probes[2].onload()
  await flush()
  assert.equal(late.url, '')
  assert.equal(state.frames.length, 1)
  assert.equal(state.frames[0], first)
  state.removeFrame(first)
  assert.equal(state.frames.length, 0)
})

test('first resolution stays behind the intro until the video closes', async t => {
  const { state, raid } = mountPanel(t, [])
  raid.round++
  raid.effects = [revive]
  await vue.nextTick()
  assert.equal(state.intro, true)
  assert.equal(state.frames[0].frame, revive)
  assert.equal(state.locked, false)
})

test('the 72 new combat elixirs target allies and all new monster skills use registered frames', async () => {
  const a = harness()
  const { actionVfx, resolveRaidVfx } = a.load('components/battle/battleChoreography')
  const data = async name => JSON.parse(await readFile(new URL(`../../server/src/main/resources/game-data/${name}.json`, import.meta.url)))
  const pills = (await data('items')).filter(i => i.usableInBattle && i.code.includes('_v2_'))
  assert.equal(pills.length, 72)
  for (const item of pills) {
    const effects = resolveRaidVfx(item.code)
    assert.ok(effects.length >= 2 && effects.every(v => v.ally && a.hasVfxAsset(v.frame)), item.code)
  }
  for (const monster of (await data('monsters')).slice(8)) {
    for (const skill of monster.skills) {
      assert.ok(actionVfx[skill.code], skill.code)
      assert.equal(actionVfx[skill.code].move === 'self', skill.type !== 'DAMAGE', skill.code)
    }
  }
})
