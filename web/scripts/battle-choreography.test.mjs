import assert from 'node:assert/strict'
import { readFile } from 'node:fs/promises'
import ts from 'typescript'

async function sourceModule(path) {
  let code = await readFile(new URL(path, import.meta.url), 'utf8')
  code = code.replace(/^import \{ hasVfxAsset \} from ['"]\.\.\/\.\.\/utils\/assets['"];?\s*$/m,
    'const hasVfxAsset = () => true')
  code = code.replace(/^import \{ preloadVfx \} from ['"]\.\.\/\.\.\/utils\/vfxPreload['"];?\s*$/m,
    'const preloadVfx = () => {}')
  code = code.replace(/^import \{ assetUrl \} from ['"]\.\.\/\.\.\/utils\/assets['"];?\s*$/m,
    "const assetUrl = path => '/assets/' + path")
  const js = ts.transpileModule(code, { compilerOptions: { target: ts.ScriptTarget.ES2022, module: ts.ModuleKind.ESNext } }).outputText
  return import('data:text/javascript;base64,' + Buffer.from(js).toString('base64'))
}
const { actionVfx, applyImpact, impactCues, turnEvents, choreography, phaseDurations, hitStopMs } = await sourceModule('../src/components/battle/battleChoreography.ts')
const { normalizeBattle } = await sourceModule('../src/components/battle/battleSnapshot.ts')
const guide = await readFile(new URL('../../docs/ASSET_RENAME_GUIDE.md', import.meta.url), 'utf8')
const assetNames = new Map([...guide.matchAll(/^\| `([^`]+)` \| `([^`]+)` \|/gm)].map(([, from, to]) => [from, to]))
const unit = name => ({ name, unitId: name, hp: 100, maxHp: 100, mp: 100, maxMp: 100, shield: 0, buffs: [] })
const before = normalizeBattle({ battleId: 'test', revision: 1, round: 1, player: unit('修士'), enemy: unit('妖兽'), recentLogs: [{ round: 1, text: '开战' }] }, 'test')
const event = { seq: 1, actor: 'player', target: 'enemy', kind: 'CAST_SKILL', actionCode: 'skill_thunder', actionName: '九霄引雷诀', dodged: false, crit: false, damage: 30, shieldAbsorbed: 10, shieldBroken: true, healHp: 0, restoreMp: 0, buffCode: null, fleeSuccess: false, killed: false }
assert.equal(before.background, '问道剑巅.webp')
assert.equal(normalizeBattle({ ...before, background: 'scenes/幽雾竹林.webp' }, 'test').background, 'scenes/幽雾竹林.webp')
const after = normalizeBattle({ ...before, revision: 2, lastTurnEvents: [event], enemy: { ...before.enemy, hp: 70 } }, 'test', before)
assert.deepEqual(turnEvents(after, before), [event])
assert.equal(normalizeBattle({ ...after, revision: 3, lastTurnEvents: undefined }, 'test', after).lastTurnEvents, undefined)
assert.equal(normalizeBattle({ battleId: 'test', revision: 3, status: 'ACTIVE' }, 'test', after).lastTurnEvents, undefined)
assert.deepEqual(turnEvents({ ...after, lastTurnEvents: [] }, before), [])
assert.equal(choreography(event).shake, 'heavy')
assert.equal(Object.keys(actionVfx).length, 54)
for (const code of ['elixir_dual_small', 'elixir_dual_medium', 'elixir_dual_supreme']) {
  assert.equal(actionVfx[code].move, 'self')
  assert.equal(actionVfx[code].cast, 'vfx_elixir_great_heal')
  assert.equal(actionVfx[code].release, 'vfx_elixir_great_mana')
}
for (const code of ['skill_metal_sword_array', 'skill_wind_blade', 'skill_earth_bastion', 'skill_water_mirror', 'skill_wood_vine_bloom', 'skill_void_sword_fall', 'elixir_battle_shield', 'elixir_battle_fury', 'elixir_battle_atk_mid', 'elixir_battle_def_mid', 'elixir_battle_spd_high']) {
  assert.ok(actionVfx[code], `${code} must have a choreography mapping`)
}
assert.equal(actionVfx.elixir_raid_immortal_tea.move, 'self')
assert.equal(actionVfx.skill_lotus_rain.release, 'vfx_lotus_rain_team')
assert.equal(actionVfx.skill_xuanwu_array.release, 'vfx_xuanwu_array_team')
for (const monster of ['monster_celestial_puppet', 'monster_void_phoenix']) {
  assert.ok(actionVfx[monster + '_strike'].impact)
  assert.equal(actionVfx[monster + '_guard'].move, 'self')
}
for (const [code, expected] of Object.entries({
  skill_frost_prison: 'vfx_frost_prison_cast', skill_fire_lotus: 'vfx_fire_lotus_cast',
  skill_star_aegis: 'vfx_star_aegis_cast', elixir_battle_def: 'vfx_elixir_iron_ward',
  elixir_battle_spd: 'vfx_elixir_stat_burst', elixir_battle_berserk: 'vfx_elixir_stat_burst',
  leopard_thunder_pounce: 'vfx_leopard_thunder_dash', wyrm_sea_fire: 'vfx_wyrm_flame_breath',
  void_sword_rain: 'vfx_sword_spirit_rain',
})) assert.equal(actionVfx[code]?.cast, expected, `${code} must use its v0.2.6 VFX`)
for (const [code, mapping] of Object.entries(actionVfx)) {
  for (const name of [mapping.cast, mapping.release, mapping.impact, mapping.end].filter(Boolean)) {
    const filename = assetNames.get(name + '.png')
    assert.ok(filename, `Rename guide must include ${name}.png`)
    await readFile(new URL('../public/assets/vfx/' + filename, import.meta.url))
  }
  assert.ok(['self', 'melee', 'projectile', 'thunder', 'flee'].includes(mapping.move), code)
}
const shown = { player: { ...before.player, hp: 10 }, enemy: { ...before.enemy, shield: 10 } }
const hit = applyImpact(shown, event, { ...after, skills: [{ code: 'skill_thunder', mpCost: 30 }] })
assert.equal(hit.enemy.hp, 70); assert.equal(hit.enemy.shield, 0); assert.equal(hit.player.mp, 70)
assert.equal(shown.enemy.hp, 100, 'presentation never mutates previous authoritative units')
const hybrid = normalizeBattle({ ...before, lastTurnEvents: [{ ...event, actionCode: 'skill_water_mirror', effectTarget: 'player', healHp: 12, restoreMp: 16 }] }, 'test').lastTurnEvents[0]
const tide = applyImpact(shown, hybrid, { ...after, skills: [{ code: 'skill_water_mirror', mpCost: 32 }] })
assert.equal(tide.player.hp, 22); assert.equal(tide.player.mp, 84); assert.equal(tide.enemy.hp, 70)
assert.deepEqual(impactCues(hybrid).slice(-2).map(c => c.side), ['player', 'player'])
const bastion = normalizeBattle({ ...before, lastTurnEvents: [{ ...event, dodged: true, effectTarget: 'player', buffCode: 'skill_earth_bastion', shieldAfter: 18 }] }, 'test').lastTurnEvents[0]
assert.equal(applyImpact(shown, bastion, after).player.shield, 18)
assert.equal(applyImpact(shown, bastion, after).enemy.shield, 10)
const oldEvent = { ...event, crit: undefined, dodged: undefined }
assert.deepEqual(normalizeBattle({ ...before, lastTurnEvents: [oldEvent] }, 'test').lastTurnEvents, [event])
const dodge = normalizeBattle({ ...before, lastTurnEvents: [{ ...event, dodged: true, crit: true, killed: true }] }, 'test').lastTurnEvents[0]
assert.equal(dodge.crit, false); assert.equal(dodge.killed, false); assert.equal(dodge.shieldBroken, false)
assert.equal(choreography(dodge).shake, 'none'); assert.equal(choreography(dodge).impact, undefined)
assert.deepEqual(impactCues(dodge), [{ side: 'enemy', kind: 'dodge', label: '闪避' }])
const miss = applyImpact(shown, dodge, { ...after, skills: [{ code: 'skill_thunder', mpCost: 30 }] })
assert.equal(miss.player.mp, 70); assert.equal(miss.enemy.hp, 100); assert.equal(miss.enemy.shield, 10)
const crit = { ...event, actionCode: 'ATTACK', kind: 'ATTACK', crit: true }
assert.equal(choreography(crit).shake, 'heavy')
assert.deepEqual(impactCues(crit).map(cue => cue.label), ['会心 -30', '护盾吸收 10', '护盾破碎'])
assert.deepEqual(impactCues({ ...crit, damage: 0, shieldBroken: false }).map(cue => cue.label), ['会心', '护盾吸收 10'])
const ice = applyImpact({ ...shown, player: { ...shown.player, spiritRoot: 'ICE', maxHp: 200 } },
  { ...event, actionCode: 'skill_qi_shield', target: 'player', buffCode: 'skill_qi_shield', damage: 0, shieldAbsorbed: 0 },
  { ...after, skills: [{ code: 'skill_qi_shield', level: 4, mpCost: 20, effect: { shieldMaxHpRatio: .12 } }] })
assert.equal(ice.player.shield, 33)
const healed = applyImpact(shown, { ...event, actor: 'player', target: 'player', kind: 'USE_ITEM', damage: 0, shieldAbsorbed: 0, healHp: 80 }, after)
assert.equal(healed.player.hp, 90, 'heal is visible before the counterattack')
const legacy = { ...after, lastTurnEvents: undefined, recentLogs: [...before.recentLogs,
  { round: 1, text: '修士施展/服用【回春丹】，恢复气血 +30' },
  { round: 1, text: '妖兽使出【扑击】，修士气血 -20（护盾吸收 8）' }] }
const [dual] = turnEvents({ ...legacy, recentLogs: [...before.recentLogs,
  { round: 1, text: '服用【九天清源丹】，恢复气血 +10，灵力 +5' }] }, before)
assert.equal(dual.actionCode, 'elixir_dual_supreme')
assert.equal(dual.healHp, 10)
assert.equal(dual.restoreMp, 5)
const fallback = turnEvents(legacy, before)
assert.equal(fallback[0].actionCode, 'elixir_hp_small'); assert.equal(fallback[0].healHp, 30)
assert.equal(fallback[1].actionCode, 'ENEMY_ATTACK'); assert.equal(fallback[1].shieldAbsorbed, 8)
const rolling = { ...before, recentLogs: Array.from({ length: 50 }, (_, i) => ({ round: i, text: 'seed' + i })) }
const rolled = { ...after, lastTurnEvents: undefined, recentLogs: [...rolling.recentLogs.slice(2), { round: 50, text: '修士使出【青锋剑气】，妖兽气血 -30' }] }
assert.equal(turnEvents(rolled, rolling)[0].actionCode, 'skill_sword_qi')
const flee = turnEvents({ ...before, lastTurnEvents: undefined, recentLogs: [...before.recentLogs, { round: 1, text: '你掠出战圈，成功脱身。' }] }, before)
assert.equal(flee[0].fleeSuccess, true)
assert.equal(hitStopMs, 65)
assert.deepEqual(phaseDurations, { CAST: 200, RELEASE: 240, IMPACT: 220, FINISH: 160 })
console.log('PASS choreography: 54 action mappings, VFX inventory, event ownership, ordered legacy fallback, rolling logs, impact HP/MP/shields, immutability, flee and timing')
