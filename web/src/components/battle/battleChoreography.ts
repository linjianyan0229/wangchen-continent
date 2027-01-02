import type { BattleSide, BattleSnapshot, BattleTurnEvent, BattleUnit } from '../../types/battle'
import { hasVfxAsset } from '../../utils/assets'
import { preloadVfx } from '../../utils/vfxPreload'

export type BattlePhase = 'CAST' | 'RELEASE' | 'IMPACT' | 'FINISH'
export type Shake = 'none' | 'light' | 'medium' | 'heavy'
export type Move = 'melee' | 'projectile' | 'thunder' | 'self' | 'flee'
export interface Choreography { cast?: string; release?: string; impact?: string; end?: string; move: Move; shake: Shake }
export interface BattleCue { side: BattleSide; label: string; kind: 'damage' | 'dodge' | 'crit' | 'heal' | 'mp' | 'shield' | 'buff'; heavy?: boolean }
export interface Playback { event: BattleTurnEvent; phase: BattlePhase; move: Choreography; key: number; reduced: boolean; hitStop: boolean }
const v = (name: string) => 'vfx_' + name
const dualRecovery: Choreography = { cast: v('elixir_great_heal'), release: v('elixir_great_mana'), move: 'self', shake: 'none' }
export const actionVfx: Record<string, Choreography> = {
  ATTACK: { release: v('basic_slash'), impact: v('hit_spark'), move: 'melee', shake: 'light' },
  skill_sword_qi: { cast: v('sword_qi_cast'), release: v('sword_qi_release'), impact: v('sword_qi_impact'), end: v('sword_qi_end'), move: 'projectile', shake: 'medium' },
  skill_thunder: { cast: v('thunder_cast'), release: v('thunder_release'), impact: v('thunder_impact'), end: v('thunder_end'), move: 'thunder', shake: 'heavy' },
  skill_qi_shield: { cast: v('shield_cast'), release: v('shield_aura'), move: 'self', shake: 'none' },
  skill_talisman_heal: { cast: v('talisman_cast'), release: v('heal_aura'), end: v('heal_aura'), move: 'self', shake: 'none' },
  skill_frost_prison: { cast: v('frost_prison_cast'), release: v('frost_prison_release'), impact: v('frost_prison_impact'), end: v('frost_prison_end'), move: 'projectile', shake: 'medium' },
  skill_fire_lotus: { cast: v('fire_lotus_cast'), release: v('fire_lotus_release'), impact: v('fire_lotus_impact'), end: v('fire_lotus_end'), move: 'projectile', shake: 'heavy' },
  skill_lotus_rain: { release: v('lotus_rain_team'), move: 'self', shake: 'none' },
  skill_xuanwu_array: { release: v('xuanwu_array_team'), move: 'self', shake: 'none' },
  skill_star_aegis: { cast: v('star_aegis_cast'), release: v('star_aegis_release'), impact: v('star_aegis_impact'), end: v('star_aegis_end'), move: 'self', shake: 'light' },
  skill_metal_sword_array: { cast: v('sword_qi_cast'), release: v('metal_sword_array'), impact: v('heavy_hit'), end: v('sword_qi_end'), move: 'projectile', shake: 'medium' },
  skill_wind_blade: { release: v('wind_blade'), impact: v('hit_spark'), end: v('wind_blade'), move: 'projectile', shake: 'medium' },
  skill_earth_bastion: { cast: v('shield_cast'), release: v('earth_bastion'), impact: v('heavy_hit'), end: v('shield_aura'), move: 'melee', shake: 'heavy' },
  skill_water_mirror: { release: v('water_mirror'), impact: v('hit_spark'), end: v('mana_aura'), move: 'projectile', shake: 'medium' },
  skill_wood_vine_bloom: { release: v('wood_vine_bloom'), impact: v('heal_aura'), end: v('wood_vine_bloom'), move: 'projectile', shake: 'light' },
  skill_void_sword_fall: { cast: v('sword_qi_cast'), release: v('void_sword_fall'), impact: v('heavy_hit'), end: v('void_sword_fall'), move: 'thunder', shake: 'heavy' },
  elixir_hp_small: { cast: v('elixir_great_heal'), release: v('elixir_great_heal'), end: v('elixir_great_heal'), move: 'self', shake: 'none' },
  elixir_hp_medium: { cast: v('elixir_great_heal'), release: v('elixir_great_heal'), end: v('elixir_great_heal'), move: 'self', shake: 'none' },
  elixir_hp_large: { cast: v('elixir_great_heal'), release: v('elixir_great_heal'), end: v('elixir_great_heal'), move: 'self', shake: 'none' },
  elixir_hp_supreme: { cast: v('elixir_great_heal'), release: v('elixir_great_heal'), end: v('elixir_great_heal'), move: 'self', shake: 'none' },
  elixir_mp_small: { cast: v('elixir_great_mana'), release: v('elixir_great_mana'), end: v('elixir_great_mana'), move: 'self', shake: 'none' },
  elixir_mp_medium: { cast: v('elixir_great_mana'), release: v('elixir_great_mana'), end: v('elixir_great_mana'), move: 'self', shake: 'none' },
  elixir_mp_large: { cast: v('elixir_great_mana'), release: v('elixir_great_mana'), end: v('elixir_great_mana'), move: 'self', shake: 'none' },
  elixir_mp_supreme: { cast: v('elixir_great_mana'), release: v('elixir_great_mana'), end: v('elixir_great_mana'), move: 'self', shake: 'none' },
  elixir_dual_small: dualRecovery,
  elixir_dual_medium: dualRecovery,
  elixir_dual_supreme: dualRecovery,
  elixir_battle_atk_mid: { cast: v('elixir_fury_aura'), release: v('buff_aura'), move: 'self', shake: 'light' },
  elixir_battle_def_mid: { cast: v('elixir_iron_ward'), release: v('elixir_iron_ward'), move: 'self', shake: 'light' },
  elixir_battle_spd_high: { cast: v('elixir_stat_burst'), release: v('elixir_stat_burst'), move: 'self', shake: 'light' },
  elixir_battle_shield: { cast: v('elixir_shield_ward'), release: v('elixir_shield_ward'), end: v('shield_aura'), move: 'self', shake: 'light' },
  elixir_battle_fury: { cast: v('elixir_fury_aura'), release: v('elixir_fury_aura'), end: v('elixir_fury_aura'), move: 'self', shake: 'medium' },
  elixir_battle_def: { cast: v('elixir_iron_ward'), release: v('elixir_iron_ward'), end: v('elixir_iron_ward'), move: 'self', shake: 'light' },
  elixir_battle_spd: { cast: v('elixir_stat_burst'), release: v('elixir_stat_burst'), end: v('elixir_stat_burst'), move: 'self', shake: 'light' },
  elixir_battle_berserk: { cast: v('elixir_stat_burst'), release: v('elixir_stat_burst'), end: v('elixir_stat_burst'), move: 'self', shake: 'medium' },
  elixir_raid_immortal_tea: { cast: v('elixir_great_heal'), release: v('elixir_great_mana'), impact: v('elixir_stat_burst'), end: v('elixir_iron_ward'), move: 'self', shake: 'none' },
  elixir_minor_tonic: { cast: v('buff_aura'), release: v('buff_aura'), end: v('buff_aura'), move: 'self', shake: 'light' },
  FLEE: { release: v('flee_smoke'), end: v('flee_smoke'), move: 'flee', shake: 'none' },
  ENEMY_ATTACK: { release: v('basic_slash'), impact: v('hit_spark'), move: 'melee', shake: 'light' },
  blood_howl_pounce: { cast: v('wolf_howl_cast'), release: v('wolf_claw_slash'), impact: v('heavy_hit'), end: v('wolf_howl_cast'), move: 'melee', shake: 'medium' },
  stone_fist: { impact: v('golem_rock_slam'), end: v('golem_rock_slam'), move: 'melee', shake: 'medium' },
  mossy_stone_guard: { cast: v('golem_rock_slam'), release: v('shield_aura'), move: 'self', shake: 'light' },
  antler_sword_wave: { cast: v('sword_qi_cast'), release: v('deer_sword_wave'), impact: v('sword_qi_impact'), end: v('sword_qi_end'), move: 'projectile', shake: 'medium' },
  leopard_thunder_pounce: { cast: v('leopard_thunder_dash'), release: v('leopard_thunder_dash'), impact: v('heavy_hit'), end: v('leopard_thunder_dash'), move: 'melee', shake: 'heavy' },
  leopard_arc_guard: { cast: v('elixir_iron_ward'), release: v('elixir_iron_ward'), move: 'self', shake: 'light' },
  wyrm_sea_fire: { cast: v('wyrm_flame_breath'), release: v('wyrm_flame_breath'), impact: v('heavy_hit'), end: v('wyrm_flame_breath'), move: 'projectile', shake: 'heavy' },
  wyrm_scale_mend: { cast: v('monster_star_shield'), release: v('elixir_great_heal'), end: v('monster_star_shield'), move: 'self', shake: 'light' },
  void_sword_rain: { cast: v('sword_spirit_rain'), release: v('sword_spirit_rain'), impact: v('heavy_hit'), end: v('sword_spirit_rain'), move: 'projectile', shake: 'heavy' },
  void_intent_aegis: { cast: v('monster_star_shield'), release: v('monster_star_shield'), end: v('monster_star_shield'), move: 'self', shake: 'light' },
  monster_celestial_puppet_strike: { release: v('golem_rock_slam'), impact: v('heavy_hit'), move: 'melee', shake: 'heavy' },
  monster_celestial_puppet_guard: { cast: v('shield_cast'), release: v('monster_star_shield'), move: 'self', shake: 'light' },
  monster_void_phoenix_strike: { cast: v('fire_lotus_cast'), release: v('wyrm_flame_breath'), impact: v('fire_lotus_impact'), end: v('fire_lotus_end'), move: 'projectile', shake: 'heavy' },
  monster_void_phoenix_guard: { cast: v('heal_aura'), release: v('monster_star_shield'), end: v('shield_aura'), move: 'self', shake: 'light' },
  azure_spirit_glow: { cast: v('heal_aura'), release: v('shield_aura'), end: v('heal_aura'), move: 'self', shake: 'none' },
}
// Variants share an existing animation across the battle, raid and preload paths.
const elixirEffects: Record<string, string> = {
  hp: 'elixir_hp_small', mp: 'elixir_mp_small', dual: 'elixir_dual_small',
  atk: 'elixir_battle_atk_mid', def: 'elixir_battle_def', spd: 'elixir_battle_spd',
  shield: 'elixir_battle_shield', berserk: 'elixir_battle_fury', raid: 'elixir_raid_immortal_tea',
}
const monsterEffects: Record<string, [string, string]> = {
  frost_spirit: ['skill_frost_prison', 'monster_celestial_puppet_guard'],
  frost_bear: ['stone_fist', 'wyrm_scale_mend'],
  nether_bone_dragon: ['wyrm_sea_fire', 'void_intent_aegis'],
  burning_spirit: ['skill_fire_lotus', 'monster_void_phoenix_guard'],
  starfall_golem: ['stone_fist', 'void_intent_aegis'],
  primordial_beast: ['antler_sword_wave', 'azure_spirit_glow'],
}
for (const [name, moves] of Object.entries(monsterEffects)) {
  moves.forEach((move, index) => { actionVfx[`monster_${name}_s${index + 1}`] = actionVfx[move]! })
}
function actionEffect(code: string) {
  if (Object.hasOwn(actionVfx, code)) return actionVfx[code]
  const family = /^elixir_([a-z]+)_v2_(?:tea)?[0-9]+$/.exec(code)?.[1]
  return family && Object.hasOwn(elixirEffects, family) ? actionVfx[elixirEffects[family]!] : undefined
}
export const solidVfx = new Set(['vfx_thunder_release', 'vfx_talisman_cast', 'vfx_golem_rock_slam', 'vfx_flee_smoke'])
export const phaseDurations = { CAST: 200, RELEASE: 240, IMPACT: 220, FINISH: 160 } as const
export const hitStopMs = 65
export function isSupportVfx(frame?: string): boolean {
  return frame === 'vfx_heal_aura' || frame === 'vfx_shield_aura' || frame === 'vfx_mana_aura'
}

const raidCore = [
  'vfx_boss_warning_sigil', 'vfx_hit_spark', 'vfx_basic_slash', 'vfx_heavy_hit',
  'vfx_heal_aura', 'vfx_mana_aura', 'vfx_buff_aura',
  'vfx_shield_aura', 'vfx_shield_block', 'vfx_shield_end', 'vfx_shield_cast',
  'vfx_elixir_great_heal', 'vfx_elixir_great_mana', 'vfx_elixir_shield_ward',
  'vfx_elixir_fury_aura', 'vfx_elixir_iron_ward', 'vfx_elixir_stat_burst',
  'vfx_lotus_rain_team', 'vfx_xuanwu_array_team', 'vfx_revive_pillar',
]

export function resolveRaidVfx(code: string): { frame: string; ally: boolean }[] {
  const frame = hasVfxAsset(code) ? code.replace(/\.png$/, '') : 'vfx_hit_spark'
  if (code.startsWith('vfx_boss_')) return [{ frame, ally: false }]
  const move = actionEffect(code)
  if (move) {
    return [move.cast, move.release, move.impact, move.end]
      .filter((frame): frame is string => !!frame)
      .map(frame => ({
        frame: hasVfxAsset(frame) ? frame : 'vfx_hit_spark',
        ally: move.move === 'self' || frame === move.cast || isSupportVfx(frame),
      }))
  }
  // The raid engine also emits raw frames, including team skills and item heals.
  const ally = isSupportVfx(frame) || frame === 'vfx_revive_pillar' || frame === 'vfx_buff_aura'
    || frame.endsWith('_team') || frame.startsWith('vfx_shield_') || frame.startsWith('vfx_elixir_')
  return [{ frame, ally }]
}

export function collectRaidVfxCodes(bossVfxCodes: string[] = [], extraActionCodes: string[] = []): string[] {
  const frames = new Set(raidCore)
  for (const code of bossVfxCodes) if (hasVfxAsset(code)) frames.add(code.replace(/\.png$/, ''))
  for (const code of extraActionCodes) {
    if (actionEffect(code)) {
      for (const { frame } of resolveRaidVfx(code)) frames.add(frame)
    }
  }
  return [...frames]
}

export function choreography(event: BattleTurnEvent): Choreography {
  const base = actionEffect(event.actionCode) ?? (event.actor === event.target
    ? { release: v('buff_aura'), move: 'self' as const, shake: 'none' as const } : actionVfx.ATTACK!)
  if (event.dodged) {
    // Only the attack misses. The caster still receives the skill's secondary effect.
    const keep = (frame?: string) => event.effectTarget === event.actor && isSupportVfx(frame) ? frame : undefined
    return { ...base, impact: keep(base.impact), end: keep(base.end), shake: 'none' }
  }
  return { ...base, shake: event.crit || event.killed ? 'heavy' : base.shake }
}
export function impactCues(event: BattleTurnEvent): BattleCue[] {
  const cues: BattleCue[] = []
  const side = event.effectTarget ?? event.target
  if (event.dodged) cues.push({ side: event.target, label: '闪避', kind: 'dodge' })
  if (event.crit) cues.push({ side: event.target, label: event.damage ? '会心 -' + event.damage : '会心', kind: 'crit', heavy: true })
  else if (event.damage) cues.push({ side: event.target, label: '-' + event.damage, kind: 'damage', heavy: event.killed || event.kind === 'CAST_SKILL' })
  if (event.shieldAbsorbed) cues.push({ side: event.target, label: '护盾吸收 ' + event.shieldAbsorbed, kind: 'shield' })
  if (event.shieldBroken) cues.push({ side: event.target, label: '护盾破碎', kind: 'shield' })
  if (event.healHp) cues.push({ side, label: '+' + event.healHp + ' 气血', kind: 'heal' })
  if (event.restoreMp) cues.push({ side, label: '+' + event.restoreMp + ' 灵力', kind: 'mp' })
  if (event.buffCode) cues.push({ side, label: /battle_def|def_v2|arc_guard/.test(event.buffCode) ? '护体减伤' : /battle_spd|spd_v2|wind_blade/.test(event.buffCode) ? '身法疾行' : /berserk|battle_fury/.test(event.buffCode) ? '天罡狂涌' : /shield|glow|aegis|earth_bastion/.test(event.buffCode) ? '护盾加持' : '获得加持', kind: 'buff' })
  if (event.kind === 'FLEE') cues.push({ side: event.actor, label: event.fleeSuccess ? '成功脱身' : '退路受阻', kind: 'buff' })
  return cues
}
const names: Record<string, string> = {
  普攻: 'ATTACK', 扑击: 'ENEMY_ATTACK', 青锋剑气: 'skill_sword_qi', 九霄引雷诀: 'skill_thunder',
  八卦护体金光: 'skill_qi_shield', 回春灵符: 'skill_talisman_heal', 回春丹: 'elixir_hp_small',
  回灵丹: 'elixir_mp_small', 大还丹: 'elixir_hp_medium', 紫元聚灵丹: 'elixir_mp_medium', 玄龟护元丹: 'elixir_battle_def',
  青露调息丹: 'elixir_dual_small', 玉髓双生丹: 'elixir_dual_medium', 九天清源丹: 'elixir_dual_supreme',
  赤焰焚锋丹: 'elixir_battle_atk_mid', 寒玉玄甲丹: 'elixir_battle_def_mid', 星遁流光丹: 'elixir_battle_spd_high',
  太初仙元露: 'elixir_raid_immortal_tea',
  缩地神行丹: 'elixir_battle_spd', 燃血天罡丹: 'elixir_battle_berserk', 奔雷突袭: 'leopard_thunder_pounce', 雷弧护体: 'leopard_arc_guard',
  焚海龙息: 'wyrm_sea_fire', 蛟鳞愈合: 'wyrm_scale_mend', 太虚剑雨: 'void_sword_rain', 剑意星盾: 'void_intent_aegis',
  玄冰镇狱印: 'skill_frost_prison', 焚天青莲斩: 'skill_fire_lotus', 周天星斗阵: 'skill_star_aegis', 凝元散: 'elixir_minor_tonic', 血啸扑咬: 'blood_howl_pounce',
  庚金剑阵: 'skill_metal_sword_array', 疾风断空刃: 'skill_wind_blade', 厚土镇岳诀: 'skill_earth_bastion',
  玄水灵潮术: 'skill_water_mirror', 青木枯荣印: 'skill_wood_vine_bloom', 太虚诛仙剑: 'skill_void_sword_fall',
  生生造化丹: 'elixir_hp_large', 太虚聚灵丹: 'elixir_mp_large', 九转回天丹: 'elixir_hp_supreme',
  仙源凝露丹: 'elixir_mp_supreme', 玄冥护盾丹: 'elixir_battle_shield', 天罡破军丹: 'elixir_battle_fury',
  山岩重拳: 'stone_fist', 磐石护体: 'mossy_stone_guard', 鹿角剑波: 'antler_sword_wave', 青冥灵光: 'azure_spirit_glow',
}
function eventBase(actor: BattleSide, target: BattleSide, code: string, name: string): BattleTurnEvent {
  return { seq: 0, actor, target, actionCode: code, actionName: name,
    kind: code === 'FLEE' ? 'FLEE' : code.startsWith('elixir_') ? 'USE_ITEM' : /^(ATTACK|ENEMY_ATTACK)$/.test(code) ? 'ATTACK' : 'CAST_SKILL',
    dodged: false, crit: false, damage: 0, shieldAbsorbed: 0, shieldBroken: false, healHp: 0, restoreMp: 0, buffCode: null, fleeSuccess: false, killed: false }
}
/** Match the rolling log window by suffix/prefix. Never replay a whole recovered history. */
export function turnEvents(state: BattleSnapshot, previous: BattleSnapshot): BattleTurnEvent[] {
  if (state.lastTurnEvents !== undefined) return state.lastTurnEvents
  let logs = state.recentLogs.filter(log => log.round >= previous.round)
  if (previous.recentLogs.length) {
    logs = []
    for (let n = Math.min(previous.recentLogs.length, state.recentLogs.length); n > 0; n--) {
      if (previous.recentLogs.slice(-n).every((log, i) => log.round === state.recentLogs[i]?.round && log.text === state.recentLogs[i]?.text)) {
        logs = state.recentLogs.slice(n); break
      }
    }
  }
  const events: BattleTurnEvent[] = []
  for (const { text } of logs) {
    const name = text.match(/【(.+?)】/)?.[1]
    const actor = text.startsWith(state.enemy.name) ? 'enemy' : 'player'
    if (/成功脱身|脱身未成/.test(text)) {
      const event = eventBase('player', 'player', 'FLEE', '逃跑'); event.fleeSuccess = text.includes('成功脱身'); events.push(event); continue
    }
    if (!name) continue
    const code = names[name] ?? state.skills.find(skill => skill.name === name)?.code ?? state.items.find(item => item.name === name)?.itemCode ?? 'UNKNOWN'
    if (text.includes('闪避了【')) {
      const event = eventBase(actor === 'player' ? 'enemy' : 'player', actor, code, name)
      event.dodged = true
      events.push(event)
      continue
    }
    const hit = text.match(/气血 -([0-9]+)(?:（护盾吸收 ([0-9]+)）)?$/)
    const target = hit ? actor === 'player' ? 'enemy' : 'player' : actor
    const event = eventBase(actor, target, code, name)
    event.crit = !!hit && text.includes('会心一击！')
    event.damage = Number(hit?.[1] ?? 0); event.shieldAbsorbed = Number(hit?.[2] ?? 0)
    event.shieldBroken = event.shieldAbsorbed > 0 && state[target].shield === 0
    event.healHp = Number(text.match(/恢复气血 [+]([0-9]+)/)?.[1] ?? 0)
    event.restoreMp = Number(text.match(/(?:恢复|，)灵力 [+]([0-9]+)/)?.[1] ?? 0)
    if (text.includes('加持') || code === 'azure_spirit_glow') event.buffCode = code
    event.killed = !!hit && state[target].hp <= 0
    events.push(event)
  }
  // Unknown or gapped legacy logs still get authoritative net feedback.
  for (const side of ['player', 'enemy'] as const) {
    const delta = state[side].hp - previous[side].hp, mp = state[side].mp - previous[side].mp
    const event = eventBase(side, side, 'UNKNOWN', '气息变化')
    if (!events.some(entry => entry.target === side && (entry.damage || entry.healHp))) {
      event.damage = Math.max(0, -delta); event.healHp = Math.max(0, delta)
    }
    if (mp > 0 && !events.some(entry => entry.target === side && entry.restoreMp)) event.restoreMp = mp
    if (event.damage || event.healHp || event.restoreMp) events.push(event)
  }
  return events.map((event, index) => ({ ...event, seq: index + 1 }))
}
/** Presentation-only health changes. Reconcile with the authoritative snapshot after FINISH. */
export function applyImpact(units: Record<BattleSide, BattleUnit>, event: BattleTurnEvent, state: BattleSnapshot) {
  const result = { player: { ...units.player }, enemy: { ...units.enemy } }
  const target = result[event.target], actor = result[event.actor]
  if (event.kind === 'CAST_SKILL' && event.actor === 'player') actor.mp = Math.max(0, actor.mp - (state.skills.find(skill => skill.code === event.actionCode)?.mpCost ?? 0))
  if (!event.dodged) {
    target.hp = Math.max(0, target.hp - event.damage)
    target.shield = Math.max(0, target.shield - event.shieldAbsorbed)
  } else if (!event.effectTarget) return result
  const side = event.effectTarget ?? event.target
  const recipient = result[side]
  recipient.hp = Math.min(recipient.maxHp, recipient.hp + event.healHp)
  recipient.mp = Math.min(recipient.maxMp, recipient.mp + event.restoreMp)
  if (event.buffCode) {
    const skill = state.skills.find(skill => skill.code === event.buffCode)
    const effect = skill?.effect as { shieldMaxHpRatio?: number } | undefined
    const ratio = effect?.shieldMaxHpRatio ?? (event.buffCode === 'azure_spirit_glow' ? .08 : event.buffCode === 'skill_qi_shield' ? .12 : 0)
    const rankPercent = 100 + 8 * (Math.min(4, skill?.level ?? 1) - 1)
    const rootPercent = recipient.spiritRoot === 'ICE' ? 112 : 100
    recipient.shield = event.shieldAfter ?? Math.max(recipient.shield, Math.floor(recipient.maxHp * ratio * rankPercent * rootPercent / 10000))
    recipient.buffs = state[side].buffs.length ? state[side].buffs : recipient.buffs
  }
  return result
}
export function preloadBattleVfx(state: BattleSnapshot) {
  const codes = ['ATTACK', 'ENEMY_ATTACK', 'FLEE', 'blood_howl_pounce', 'stone_fist', 'mossy_stone_guard', 'antler_sword_wave', 'azure_spirit_glow',
    'skill_frost_prison', 'skill_fire_lotus', 'skill_star_aegis', 'leopard_thunder_pounce', 'leopard_arc_guard',
    'wyrm_sea_fire', 'wyrm_scale_mend', 'void_sword_rain', 'void_intent_aegis', 'monster_celestial_puppet_guard', 'monster_void_phoenix_guard',
    ...state.skills.map(skill => skill.code), ...state.items.map(item => item.itemCode)]
  const frames = new Set(['vfx_shield_aura', 'vfx_shield_block', 'vfx_shield_end', 'vfx_heavy_hit', 'vfx_hit_spark'])
  codes.forEach(code => { const row = actionEffect(code); if (row) [row.cast, row.release, row.impact, row.end].forEach(frame => { if (frame) frames.add(frame) }) })
  void preloadVfx(frames)
}
