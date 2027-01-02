import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import { test } from 'node:test'
import { fileURLToPath } from 'node:url'
import { runInNewContext } from 'node:vm'
import { compileScript, compileStyle, parse } from '@vue/compiler-sfc'
import postcss from 'postcss'
import ts from 'typescript'
import * as vue from 'vue'

// Run directly: node web/scripts/battle-vfx.test.mjs
// Compile the actual script, template and scoped styles; mock only the renderer host.
const componentUrl = new URL('../src/components/battle/BattleVfxLayer.vue', import.meta.url)
const componentFilename = fileURLToPath(componentUrl)
const guide = await readFile(new URL('../../docs/ASSET_RENAME_GUIDE.md', import.meta.url), 'utf8')
const localizedAssets = new Map([...guide.matchAll(/^\| `([^`]+)` \| `([^`]+)` \|/gm)].map(([, from, to]) => [from, to]))
const originalAssets = new Map([...localizedAssets].map(([from, to]) => [to, from]))
const { descriptor, errors } = parse(await readFile(componentUrl, 'utf8'), { filename: componentFilename })
assert.deepEqual(errors, [], 'BattleVfxLayer.vue must parse')
const scopeId = 'data-v-battle-vfx-test'
const script = compileScript(descriptor, { id: scopeId, inlineTemplate: true })
function transpile(source, filename) {
  const { outputText, diagnostics } = ts.transpileModule(source, {
    fileName: filename, reportDiagnostics: true,
    compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.CommonJS },
  })
  assert.deepEqual(diagnostics, [], `${filename} must transpile`)
  return outputText
}
function execute(code, filename, imports = {}) {
  const exports = {}
  runInNewContext(code, {
    exports, module: { exports },
    require(name) {
      assert.ok(Object.hasOwn(imports, name), `Unexpected runtime import: ${name}`)
      return imports[name]
    },
  }, { filename })
  return exports
}
const choreographyUrl = new URL('../src/components/battle/battleChoreography.ts', import.meta.url)
const assetModule = {
  vfxAsset(name) {
    const filename = localizedAssets.get(name + '.png')
    assert.ok(filename, `Rename guide must include ${name}.png`)
    return '/assets/vfx/' + encodeURIComponent(filename)
  },
}
const choreography = execute(transpile(await readFile(choreographyUrl, 'utf8'), fileURLToPath(choreographyUrl)), fileURLToPath(choreographyUrl), {
  '../../utils/assets': assetModule,
  '../../utils/vfxPreload': { preloadVfx() {} },
})
const component = execute(transpile(script.content, componentFilename + '.ts'), componentFilename, {
  vue, './battleChoreography': choreography, '../../utils/assets': assetModule,
}).default
component.__scopeId = scopeId
const css = postcss.root()
for (const style of descriptor.styles) {
  const compiled = compileStyle({ source: style.content, filename: componentFilename, id: scopeId, scoped: style.scoped })
  assert.deepEqual(compiled.errors, [], 'actual component styles must compile')
  css.append(postcss.parse(compiled.code).nodes)
}
const rules = []
css.walkRules(rule => rules.push(rule))
const declaration = (rule, property) => rule.nodes.find(node => node.type === 'decl' && node.prop === property)
const selectorIncludes = (rule, selector) => rule.selector.replaceAll(`[${scopeId}]`, '').split(',').map(value => value.trim()).includes(selector)
function styleRule(selector) {
  const rule = rules.find(entry => selectorIncludes(entry, selector))
  assert.ok(rule, `Missing style rule: ${selector}`)
  return rule
}

function hostNode(type, text = '') { return { type, text, props: {}, parent: null, children: [], scopes: [] } }
function removeNode(node) {
  const index = node.parent?.children.indexOf(node) ?? -1
  if (index >= 0) node.parent.children.splice(index, 1)
  node.parent = null
}
const renderer = vue.createRenderer({
  createElement: type => hostNode(type),
  createText: text => hostNode('#text', text),
  createComment: text => hostNode('#comment', text),
  insert(child, parent, anchor = null) {
    removeNode(child)
    const index = anchor ? parent.children.indexOf(anchor) : -1
    parent.children.splice(index < 0 ? parent.children.length : index, 0, child)
    child.parent = parent
  },
  remove: removeNode,
  parentNode: node => node.parent,
  nextSibling: node => node.parent?.children[node.parent.children.indexOf(node) + 1] ?? null,
  setText(node, text) { node.text = text },
  setElementText(node, text) {
    node.children.forEach(child => { child.parent = null })
    node.children = []; node.text = text
  },
  patchProp(node, key, previous, next) {
    if (next == null) delete node.props[key]
    else node.props[key] = key === 'style' && typeof next === 'object' ? { ...next } : next
  },
  setScopeId(node, id) { node.scopes.push(id) },
})
const walk = node => [node, ...node.children.flatMap(walk)]
const classes = node => new Set((node.props.class ?? '').split(/\s+/).filter(Boolean))
const textContent = node => node.text + node.children.map(textContent).join('')
const phases = ['CAST', 'RELEASE', 'IMPACT', 'FINISH']
const fixtures = [
  ...['elixir_dual_small', 'elixir_dual_medium', 'elixir_dual_supreme'].map(code =>
    ({ code, move: 'self', frames: ['elixir_great_heal', 'elixir_great_mana', 'elixir_great_mana', ''] })),
  { code: 'elixir_battle_atk_mid', move: 'self', frames: ['elixir_fury_aura', 'buff_aura', 'buff_aura', ''] },
  { code: 'elixir_battle_def_mid', move: 'self', frames: ['elixir_iron_ward', 'elixir_iron_ward', 'elixir_iron_ward', ''] },
  { code: 'elixir_battle_spd_high', move: 'self', frames: ['elixir_stat_burst', 'elixir_stat_burst', 'elixir_stat_burst', ''] },
  { code: 'ATTACK', move: 'melee', frames: ['', 'basic_slash', 'hit_spark', ''] },
  { code: 'skill_sword_qi', move: 'projectile', frames: ['sword_qi_cast', 'sword_qi_release', 'sword_qi_impact heavy_hit hit_spark', 'sword_qi_end'] },
  { code: 'skill_thunder', move: 'thunder', frames: ['thunder_cast', 'thunder_release', 'thunder_impact heavy_hit', 'thunder_end'] },
  { code: 'skill_frost_prison', move: 'projectile', frames: ['frost_prison_cast', 'frost_prison_release', 'frost_prison_impact heavy_hit', 'frost_prison_end'] },
  { code: 'skill_fire_lotus', move: 'projectile', frames: ['fire_lotus_cast', 'fire_lotus_release', 'fire_lotus_impact heavy_hit', 'fire_lotus_end'] },
  { code: 'skill_lotus_rain', move: 'self', frames: ['', 'lotus_rain_team', 'lotus_rain_team', ''] },
  { code: 'skill_xuanwu_array', move: 'self', frames: ['', 'xuanwu_array_team', 'xuanwu_array_team', ''] },
  { code: 'monster_celestial_puppet_strike', move: 'melee', enemy: true, frames: ['', 'golem_rock_slam', 'heavy_hit', ''] },
  { code: 'monster_celestial_puppet_guard', move: 'self', enemy: true, frames: ['shield_cast', 'monster_star_shield', 'monster_star_shield', ''] },
  { code: 'monster_void_phoenix_strike', move: 'projectile', enemy: true, frames: ['fire_lotus_cast', 'wyrm_flame_breath', 'fire_lotus_impact heavy_hit', 'fire_lotus_end'] },
  { code: 'monster_void_phoenix_guard', move: 'self', enemy: true, frames: ['heal_aura', 'monster_star_shield', 'monster_star_shield', 'shield_aura'] },
  { code: 'skill_star_aegis', move: 'self', frames: ['star_aegis_cast', 'star_aegis_release', 'star_aegis_impact', 'star_aegis_end'] },
  { code: 'skill_qi_shield', move: 'self', frames: ['shield_cast', 'shield_aura', 'shield_aura', ''] },
  { code: 'skill_talisman_heal', move: 'self', frames: ['talisman_cast', 'heal_aura', 'heal_aura', 'heal_aura'] },
  { code: 'elixir_hp_small', move: 'self', frames: ['elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal'] },
  { code: 'elixir_hp_medium', move: 'self', frames: ['elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal'] },
  { code: 'elixir_mp_small', move: 'self', frames: ['elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana'] },
  { code: 'elixir_mp_medium', move: 'self', frames: ['elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana'] },
  { code: 'elixir_battle_def', move: 'self', frames: ['elixir_iron_ward', 'elixir_iron_ward', 'elixir_iron_ward', 'elixir_iron_ward'] },
  { code: 'elixir_battle_spd', move: 'self', frames: ['elixir_stat_burst', 'elixir_stat_burst', 'elixir_stat_burst', 'elixir_stat_burst'] },
  { code: 'elixir_battle_berserk', move: 'self', frames: ['elixir_stat_burst', 'elixir_stat_burst', 'elixir_stat_burst', 'elixir_stat_burst'] },
  { code: 'elixir_raid_immortal_tea', move: 'self', frames: ['elixir_great_heal', 'elixir_great_mana', 'elixir_stat_burst', 'elixir_iron_ward'] },
  { code: 'elixir_minor_tonic', move: 'self', frames: ['buff_aura', 'buff_aura', 'buff_aura', 'buff_aura'] },
  { code: 'FLEE', move: 'flee', frames: ['', 'flee_smoke', 'flee_smoke', 'flee_smoke'] },
  { code: 'ENEMY_ATTACK', move: 'melee', enemy: true, frames: ['', 'basic_slash', 'hit_spark', ''] },
  { code: 'blood_howl_pounce', move: 'melee', enemy: true, frames: ['wolf_howl_cast', 'wolf_claw_slash', 'heavy_hit', 'wolf_howl_cast'] },
  { code: 'stone_fist', move: 'melee', enemy: true, frames: ['', '', 'golem_rock_slam heavy_hit', 'golem_rock_slam'] },
  { code: 'mossy_stone_guard', move: 'self', enemy: true, frames: ['golem_rock_slam', 'shield_aura', 'shield_aura', ''] },
  { code: 'antler_sword_wave', move: 'projectile', enemy: true, frames: ['sword_qi_cast', 'deer_sword_wave', 'sword_qi_impact heavy_hit', 'sword_qi_end'] },
  { code: 'leopard_thunder_pounce', move: 'melee', enemy: true, frames: ['leopard_thunder_dash', 'leopard_thunder_dash', 'heavy_hit', 'leopard_thunder_dash'] },
  { code: 'leopard_arc_guard', move: 'self', enemy: true, frames: ['elixir_iron_ward', 'elixir_iron_ward', 'elixir_iron_ward', ''] },
  { code: 'wyrm_sea_fire', move: 'projectile', enemy: true, frames: ['wyrm_flame_breath', 'wyrm_flame_breath', 'heavy_hit', 'wyrm_flame_breath'] },
  { code: 'wyrm_scale_mend', move: 'self', enemy: true, frames: ['monster_star_shield', 'elixir_great_heal', 'elixir_great_heal', 'monster_star_shield'] },
  { code: 'void_sword_rain', move: 'projectile', enemy: true, frames: ['sword_spirit_rain', 'sword_spirit_rain', 'heavy_hit', 'sword_spirit_rain'] },
  { code: 'void_intent_aegis', move: 'self', enemy: true, frames: ['monster_star_shield', 'monster_star_shield', 'monster_star_shield', 'monster_star_shield'] },
  { code: 'azure_spirit_glow', move: 'self', enemy: true, frames: ['heal_aura', 'shield_aura', 'shield_aura', 'heal_aura'] },
  { code: 'skill_metal_sword_array', move: 'projectile', frames: ['sword_qi_cast', 'metal_sword_array', 'heavy_hit', 'sword_qi_end'] },
  { code: 'skill_wind_blade', move: 'projectile', frames: ['', 'wind_blade', 'hit_spark heavy_hit', 'wind_blade'] },
  { code: 'skill_earth_bastion', move: 'melee', frames: ['shield_cast', 'earth_bastion', 'heavy_hit', 'shield_aura'] },
  { code: 'skill_water_mirror', move: 'projectile', frames: ['', 'water_mirror', 'hit_spark heavy_hit', 'mana_aura'] },
  { code: 'skill_wood_vine_bloom', move: 'projectile', frames: ['', 'wood_vine_bloom', 'heal_aura heavy_hit', 'wood_vine_bloom'] },
  { code: 'skill_void_sword_fall', move: 'thunder', frames: ['sword_qi_cast', 'void_sword_fall', 'heavy_hit', 'void_sword_fall'] },
  { code: 'elixir_battle_shield', move: 'self', frames: ['elixir_shield_ward', 'elixir_shield_ward', 'elixir_shield_ward', 'shield_aura'] },
  { code: 'elixir_battle_fury', move: 'self', frames: ['elixir_fury_aura', 'elixir_fury_aura', 'elixir_fury_aura', 'elixir_fury_aura'] },
  { code: 'elixir_hp_large', move: 'self', frames: ['elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal'] },
  { code: 'elixir_hp_supreme', move: 'self', frames: ['elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal', 'elixir_great_heal'] },
  { code: 'elixir_mp_large', move: 'self', frames: ['elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana'] },
  { code: 'elixir_mp_supreme', move: 'self', frames: ['elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana', 'elixir_great_mana'] },
]
for (const [name, strike, guard] of [
  ['frost_spirit', 'skill_frost_prison', 'monster_celestial_puppet_guard'],
  ['frost_bear', 'stone_fist', 'wyrm_scale_mend'],
  ['nether_bone_dragon', 'wyrm_sea_fire', 'void_intent_aegis'],
  ['burning_spirit', 'skill_fire_lotus', 'monster_void_phoenix_guard'],
  ['starfall_golem', 'stone_fist', 'void_intent_aegis'],
  ['primordial_beast', 'antler_sword_wave', 'azure_spirit_glow'],
]) {
  for (const [index, source] of [strike, guard].entries()) {
    const original = fixtures.find(f => f.code === source)
    fixtures.push({ ...original, enemy: true, code: `monster_${name}_s${index + 1}` })
  }
}
let sequence = 0
function playback(code, phase = 'RELEASE', overrides = {}, options = {}) {
  const fixture = fixtures.find(entry => entry.code === code)
  assert.ok(fixture, `Unknown fixture: ${code}`)
  const actor = fixture.enemy ? 'enemy' : 'player'
  const self = fixture.move === 'self' || fixture.move === 'flee'
  const event = {
    seq: 1, actor, target: self ? actor : actor === 'player' ? 'enemy' : 'player',
    kind: code === 'FLEE' ? 'FLEE' : code.startsWith('elixir_') ? 'USE_ITEM' : /^(ATTACK|ENEMY_ATTACK)$/.test(code) ? 'ATTACK' : 'CAST_SKILL',
    actionCode: code, actionName: `测试招式 ${code}`, damage: self ? 0 : 30, shieldAbsorbed: 0, shieldBroken: false,
    healHp: 0, restoreMp: 0, buffCode: null, fleeSuccess: false, killed: false, ...overrides,
  }
  return { key: ++sequence, event, phase, move: choreography.choreography(event), reduced: false, hitStop: false, ...options }
}
function harness(t) {
  const root = hostNode('root'), current = vue.shallowRef(null)
  const app = renderer.createApp({ render: () => vue.h(component, { playback: current.value }) })
  app.config.errorHandler = error => { throw error }
  app.config.warnHandler = message => assert.fail(message)
  app.mount(root)
  t.after(() => app.unmount())
  return {
    root, nodes: () => walk(root), frames: () => walk(root).filter(node => node.type === 'img'),
    layer: () => walk(root).find(node => classes(node).has('battle-vfx-layer')),
    async show(value) { current.value = value; await vue.nextTick() },
  }
}
function frameName(node) {
  const url = new URL(node.props.src, 'http://localhost')
  assert.equal(url.pathname.split('/')[1], 'assets', `Unexpected VFX source: ${node.props.src}`)
  assert.equal(url.pathname.split('/')[2], 'vfx', `Unexpected VFX source: ${node.props.src}`)
  const localized = decodeURIComponent(url.pathname.split('/')[3])
  const original = originalAssets.get(localized)
  assert.ok(original, `VFX filename must be in rename guide: ${localized}`)
  return original.replace(/\.png$/, '')
}
const assetChecks = new Map()
async function checkAsset(frame) {
  const name = frameName(frame)
  const localized = localizedAssets.get(name + '.png')
  assert.ok(localized, `Rename guide must include ${name}.png`)
  if (!assetChecks.has(name)) assetChecks.set(name, readFile(new URL('../public/assets/vfx/' + localized, import.meta.url)).then(data => {
    assert.equal(data.subarray(0, 8).toString('hex'), '89504e470d0a1a0a', `${name} must exist as a PNG`)
    assert.equal(data.readUInt32BE(16), 256, `${name} width`)
    assert.equal(data.readUInt32BE(20), 256, `${name} height`)
  }))
  await assetChecks.get(name)
}

test('fixture inventory covers exactly all 66 actual mappings', () => {
  assert.equal(fixtures.length, 66)
  assert.deepEqual(Object.keys(choreography.actionVfx).sort(), fixtures.map(entry => entry.code).sort())
})

for (const fixture of fixtures) {
  test(`${fixture.code}: real template renders all four phases with existing assets and correct sides`, async t => {
    const h = harness(t)
    for (const [index, phase] of phases.entries()) {
      const state = playback(fixture.code, phase)
      await h.show(state)
      assert.equal(state.move.move, fixture.move)
      const frames = h.frames()
      const expected = fixture.frames[index].split(' ').filter(Boolean).map(name => 'vfx_' + name)
      assert.deepEqual(frames.map(frameName), expected, `${fixture.code} ${phase}`)
      const side = phase === 'CAST' ? state.event.actor : state.event.target
      for (const frame of frames) {
        const names = classes(frame)
        for (const name of ['vfx-frame', `phase-${phase.toLowerCase()}`, `move-${fixture.move}`, `vfx-${side}`]) assert.ok(names.has(name), `${fixture.code} ${phase}: ${name}`)
        assert.ok(!names.has(`vfx-${side === 'player' ? 'enemy' : 'player'}`))
        assert.equal(frame.props.alt, '')
        await checkAsset(frame)
      }
      assert.equal(h.layer().props['aria-hidden'], 'true')
      assert.ok(!classes(h.layer()).has('vfx-reduced'))
    }
    await h.show(null)
    assert.equal(h.frames().length, 0, 'clearing playback removes stale phase frames')
    assert.equal(h.nodes().filter(node => classes(node).has('vfx-action-name') || classes(node).has('vfx-dim')).length, 0)
  })
}

for (const actor of ['player', 'enemy']) {
  test(`${actor} impact: shield absorption and break add distinct target frames only at impact`, async t => {
    const h = harness(t), target = actor === 'player' ? 'enemy' : 'player'
    for (const [shieldAbsorbed, shieldBroken] of [[0, false], [12, false], [12, true], [0, true]]) {
      for (const phase of phases) {
        await h.show(playback(actor === 'player' ? 'ATTACK' : 'ENEMY_ATTACK', phase, { actor, target, damage: 0, shieldAbsorbed, shieldBroken }))
        const blocks = h.frames().filter(frame => classes(frame).has('block'))
        const breaks = h.frames().filter(frame => classes(frame).has('break'))
        assert.equal(blocks.length, Number(phase === 'IMPACT' && shieldAbsorbed > 0))
        assert.equal(breaks.length, Number(phase === 'IMPACT' && shieldBroken))
        for (const frame of [...blocks, ...breaks]) {
          assert.equal(frameName(frame), classes(frame).has('block') ? 'vfx_shield_block' : 'vfx_shield_end')
          assert.ok(classes(frame).has(`vfx-${target}`))
          await checkAsset(frame)
        }
        if (phase === 'IMPACT') assert.equal(h.frames().filter(frame => frameName(frame) === 'vfx_hit_spark').length, 1, 'main hit feedback is not duplicated')
      }
    }
  })
}

test('four solid assets render with normal blend markers; glowing frames retain screen blending', async t => {
  const h = harness(t)
  const expected = ['vfx_thunder_release', 'vfx_talisman_cast', 'vfx_golem_rock_slam', 'vfx_flee_smoke']
  assert.deepEqual([...choreography.solidVfx].sort(), [...expected].sort())
  const seen = new Set()
  for (const fixture of fixtures) for (const phase of phases) {
    await h.show(playback(fixture.code, phase))
    for (const frame of h.frames()) {
      const name = frameName(frame)
      assert.equal(classes(frame).has('solid'), expected.includes(name), name)
      if (classes(frame).has('solid')) seen.add(name)
    }
  }
  assert.deepEqual([...seen].sort(), [...expected].sort())
  assert.equal(declaration(styleRule('.vfx-frame'), 'mix-blend-mode').value, 'screen')
  assert.equal(declaration(styleRule('.vfx-frame.solid'), 'mix-blend-mode').value, 'normal')
})

test('enemy art defaults to horizontal mirroring except native left-facing attacks', async t => {
  const h = harness(t)
  for (const [code, name, reverse] of [
    ['ATTACK', 'vfx_basic_slash', false],
    ['ENEMY_ATTACK', 'vfx_basic_slash', true],
    ['blood_howl_pounce', 'vfx_wolf_claw_slash', false],
    ['antler_sword_wave', 'vfx_deer_sword_wave', false],
    ['void_sword_rain', 'vfx_sword_spirit_rain', false],
    ['leopard_thunder_pounce', 'vfx_leopard_thunder_dash', true],
    ['wyrm_sea_fire', 'vfx_wyrm_flame_breath', true],
  ]) {
    const state = playback(code)
    await h.show(state)
    assert.equal(h.frames().length, 1)
    const frame = h.frames()[0]
    assert.equal(frameName(frame), name)
    assert.equal(classes(frame).has('reverse'), reverse, code)
    for (const axis of ['x', 'y']) {
      assert.equal(frame.props.style['--origin-' + axis], `var(--${state.event.actor}-${axis})`)
      assert.equal(frame.props.style['--target-' + axis], `var(--${state.event.target}-${axis})`)
    }
  }
  assert.equal(declaration(styleRule('.vfx-frame.move-melee.reverse.phase-release'), '--mirror').value, '-1')
  assert.equal(declaration(styleRule('.vfx-frame.move-projectile.phase-release.reverse'), '--mirror').value, '-1')
})

test('impact and projectile endpoints use both axes of the arena anchors', () => {
  const frame = styleRule('.vfx-frame')
  assert.equal(declaration(frame, 'left').value, 'var(--target-x)')
  assert.equal(declaration(frame, 'top').value, 'var(--target-y)')
  const flight = css.nodes.find(node => node.name === 'keyframes' && node.params.startsWith('vfx-projectile'))
  const [start, end] = flight.nodes
  assert.match(declaration(start, 'left').value, /var\(--origin-x\)/)
  assert.equal(declaration(start, 'top').value, 'var(--origin-y)')
  assert.equal(declaration(end, 'left').value, 'var(--target-x)')
  assert.equal(declaration(end, 'top').value, 'var(--target-y)')
  assert.equal(declaration(styleRule('.vfx-frame.move-thunder.phase-release'), 'top').value, 'var(--strike-y)')
})

test('reduced playback keeps static feedback and action names while suppressing background dimming', async t => {
  const h = harness(t)
  for (const code of ['skill_sword_qi', 'skill_thunder']) for (const phase of phases) {
    await h.show(playback(code, phase))
    const expectedFrames = h.frames().map(frameName)
    const special = phase === 'CAST' || phase === 'RELEASE'
    assert.equal(h.nodes().filter(node => classes(node).has('vfx-dim')).length, Number(special))
    const reduced = playback(code, phase, {}, { reduced: true })
    await h.show(reduced)
    assert.ok(classes(h.layer()).has('vfx-reduced'))
    assert.deepEqual(h.frames().map(frameName), expectedFrames)
    assert.equal(h.nodes().filter(node => classes(node).has('vfx-dim')).length, 0)
    const names = h.nodes().filter(node => classes(node).has('vfx-action-name'))
    assert.equal(names.length, Number(special))
    if (special) assert.equal(textContent(names[0]), `【${reduced.event.actionName}】`)
  }
  const rule = styleRule('.vfx-reduced .vfx-frame')
  assert.equal(declaration(rule, 'animation').value, 'vfx-static-battle-vfx-test 180ms linear both')
  assert.equal(declaration(rule, 'animation').important, true)
  assert.equal(declaration(rule, 'transform').value, 'translate(-50%, -50%)')
  const staticFrames = []
  css.walkAtRules('keyframes', entry => { if (entry.params === 'vfx-static-battle-vfx-test') staticFrames.push(entry) })
  assert.equal(staticFrames.length, 1)
  const properties = []
  staticFrames[0].walkDecls(entry => properties.push(entry.prop))
  assert.deepEqual(properties, ['opacity', 'opacity'], 'static keyframes must not translate, shake or scale')
  const systemRule = rules.find(entry => selectorIncludes(entry, '.vfx-frame') && entry.parent.type === 'atrule' && entry.parent.params === '(prefers-reduced-motion: reduce)')
  assert.ok(systemRule, 'system reduced motion must select static rendering')
  assert.equal(declaration(systemRule, 'animation').value, 'vfx-static-battle-vfx-test 180ms linear both')
  assert.equal(declaration(systemRule, 'animation').important, true)
})

test('self effects and flee remain on the actor; attack cast starts on the actor then reaches its target', async t => {
  const h = harness(t)
  for (const actor of ['player', 'enemy']) {
    const opposite = actor === 'player' ? 'enemy' : 'player'
    for (const code of ['skill_talisman_heal', 'mossy_stone_guard', 'azure_spirit_glow', 'FLEE']) {
      for (const phase of phases) {
        // Even if a snapshot carries an opposite target, self/flee placement follows the actor.
        await h.show(playback(code, phase, { actor, target: opposite }))
        for (const frame of h.frames()) assert.ok(classes(frame).has(`vfx-${actor}`), `${code} ${phase} follows ${actor}`)
      }
      await h.show(playback(code, 'RELEASE', { actor, target: actor }, { reduced: true }))
      for (const frame of h.frames()) {
        assert.ok(classes(frame).has(`vfx-${actor}`))
        assert.equal(frame.props.style['--target-x'], `var(--${actor}-x)`)
        assert.equal(frame.props.style['--target-y'], `var(--${actor}-y)`)
      }
    }
    for (const phase of phases) {
      await h.show(playback('skill_sword_qi', phase, { actor, target: opposite }))
      for (const frame of h.frames()) assert.ok(classes(frame).has(`vfx-${phase === 'CAST' ? actor : opposite}`))
    }
  }
})

test('hybrid skills keep caster auras separate from enemy hits, including on dodge and reduced motion', async t => {
  const h = harness(t)
  for (const [code, phase, aura] of [
    ['skill_earth_bastion', 'FINISH', 'vfx_shield_aura'],
    ['skill_water_mirror', 'FINISH', 'vfx_mana_aura'],
    ['skill_wood_vine_bloom', 'IMPACT', 'vfx_heal_aura'],
  ]) {
    for (const reduced of [false, true]) for (const dodged of [false, true]) {
      const event = { effectTarget: 'player', dodged, damage: dodged ? 0 : 30 }
      await h.show(playback(code, reduced ? 'IMPACT' : phase, event, { reduced }))
      const frames = h.frames()
      assert.equal(frames.filter(frame => frameName(frame) === aura).length, 1)
      if (dodged) assert.equal(frames.length, 1, 'a miss leaves only the caster aura')
      for (const frame of frames) {
        const caster = frameName(frame) === aura
        assert.ok(classes(frame).has(caster ? 'vfx-player' : 'vfx-enemy'))
        assert.equal(frame.props.style['--target-x'], caster ? 'var(--player-x)' : 'var(--enemy-x)')
        assert.equal(frame.props.style['--target-y'], caster ? 'var(--player-y)' : 'var(--enemy-y)')
      }
    }
  }
})

test('fatal impact uses heavy feedback and distinct keyed phases replace old images', async t => {
  const h = harness(t)
  await h.show(playback('ATTACK', 'IMPACT', { killed: true }))
  assert.deepEqual(h.frames().map(frameName), ['vfx_hit_spark', 'vfx_heavy_hit'])
  assert.ok(classes(h.frames()[1]).has('feedback'))
  const old = [...h.frames()]
  await h.show(playback('skill_thunder', 'CAST'))
  assert.deepEqual(h.frames().map(frameName), ['vfx_thunder_cast'])
  assert.ok(old.every(frame => frame.parent === null), 'stale keyed images are removed')
  await h.show(null)
  assert.equal(h.frames().length, 0)
})

test('dodge keeps release without hit frames; critical attacks emit exactly one heavy burst', async t => {
  const h = harness(t)
  await h.show(playback('skill_thunder', 'RELEASE', { dodged: true, damage: 0 }))
  assert.deepEqual(h.frames().map(frameName), ['vfx_thunder_release'])
  for (const phase of ['IMPACT', 'FINISH']) {
    await h.show(playback('skill_thunder', phase, { dodged: true, damage: 0 }))
    assert.equal(h.frames().length, 0)
  }
  for (const code of ['ATTACK', 'ENEMY_ATTACK', 'blood_howl_pounce', 'skill_thunder']) {
    await h.show(playback(code, 'IMPACT', { crit: true }))
    assert.equal(h.frames().filter(node => frameName(node) === 'vfx_heavy_hit').length, 1, code)
  }
})
