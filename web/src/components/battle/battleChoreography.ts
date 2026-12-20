import type { BattleSide, BattleSnapshot, BattleTurnEvent, BattleUnit } from '../../types/battle'

export type BattlePhase = 'CAST' | 'RELEASE' | 'IMPACT' | 'FINISH'
export type Shake = 'none' | 'light' | 'medium' | 'heavy'
export type Move = 'melee' | 'projectile' | 'thunder' | 'self' | 'flee'
export interface Choreography { cast?: string; release?: string; impact?: string; end?: string; move: Move; shake: Shake }
export interface BattleCue { side: BattleSide; label: string; kind: 'damage' | 'dodge' | 'crit' | 'heal' | 'mp' | 'shield' | 'buff'; heavy?: boolean }
export interface Playback { event: BattleTurnEvent; phase: BattlePhase; move: Choreography; key: number; reduced: boolean; hitStop: boolean }
const v = (name: string) => 'vfx_' + name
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
  elixir_hp_small: { cast: v('elixir_great_heal'), release: v('elixir_great_heal'), end: v('elixir_great_heal'), move: 'self', shake: 'none' },
  elixir_hp_medium: { cast: v('elixir_great_heal'), release: v('elixir_great_heal'), end: v('elixir_great_heal'), move: 'self', shake: 'none' },
  elixir_mp_small: { cast: v('elixir_great_mana'), release: v('elixir_great_mana'), end: v('elixir_great_mana'), move: 'self', shake: 'none' },
  elixir_mp_medium: { cast: v('elixir_great_mana'), release: v('elixir_great_mana'), end: v('elixir_great_mana'), move: 'self', shake: 'none' },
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
export const solidVfx = new Set(['vfx_thunder_release', 'vfx_talisman_cast', 'vfx_golem_rock_slam', 'vfx_flee_smoke'])
export const phaseDurations = { CAST: 200, RELEASE: 240, IMPACT: 220, FINISH: 160 } as const
export const hitStopMs = 65
export function choreography(event: BattleTurnEvent): Choreography {
  const base = actionVfx[event.actionCode] ?? (event.actor === event.target
    ? { release: v('buff_aura'), move: 'self' as const, shake: 'none' as const } : actionVfx.ATTACK!)
  if (event.dodged) return { ...base, impact: undefined, end: undefined, shake: 'none' }
  return { ...base, shake: event.crit || event.killed ? 'heavy' : base.shake }
}
export function impactCues(event: BattleTurnEvent): BattleCue[] {
  if (event.dodged) return [{ side: event.target, label: '闪避', kind: 'dodge' }]
  const cues: BattleCue[] = []
  if (event.crit) cues.push({ side: event.target, label: event.damage ? '会心 -' + event.damage : '会心', kind: 'crit', heavy: true })
  else if (event.damage) cues.push({ side: event.target, label: '-' + event.damage, kind: 'damage', heavy: event.killed || event.kind === 'CAST_SKILL' })
  if (event.shieldAbsorbed) cues.push({ side: event.target, label: '护盾吸收 ' + event.shieldAbsorbed, kind: 'shield' })
  if (event.shieldBroken) cues.push({ side: event.target, label: '护盾破碎', kind: 'shield' })
  if (event.healHp) cues.push({ side: event.target, label: '+' + event.healHp + ' 气血', kind: 'heal' })
  if (event.restoreMp) cues.push({ side: event.target, label: '+' + event.restoreMp + ' 灵力', kind: 'mp' })
  if (event.buffCode) cues.push({ side: event.target, label: /battle_def|arc_guard/.test(event.buffCode) ? '护体减伤' : /battle_spd/.test(event.buffCode) ? '身法疾行' : /berserk/.test(event.buffCode) ? '天罡狂涌' : /shield|glow|aegis/.test(event.buffCode) ? '护盾加持' : '获得加持', kind: 'buff' })
  if (event.kind === 'FLEE') cues.push({ side: event.actor, label: event.fleeSuccess ? '成功脱身' : '退路受阻', kind: 'buff' })
  return cues
}
const names: Record<string, string> = {
  普攻: 'ATTACK', 扑击: 'ENEMY_ATTACK', 青锋剑气: 'skill_sword_qi', 九霄引雷诀: 'skill_thunder',
  八卦护体金光: 'skill_qi_shield', 回春灵符: 'skill_talisman_heal', 回春丹: 'elixir_hp_small',
  回灵丹: 'elixir_mp_small', 大还丹: 'elixir_hp_medium', 紫元聚灵丹: 'elixir_mp_medium', 玄龟护元丹: 'elixir_battle_def',
  太初仙元露: 'elixir_raid_immortal_tea',
  缩地神行丹: 'elixir_battle_spd', 燃血天罡丹: 'elixir_battle_berserk', 奔雷突袭: 'leopard_thunder_pounce', 雷弧护体: 'leopard_arc_guard',
  焚海龙息: 'wyrm_sea_fire', 蛟鳞愈合: 'wyrm_scale_mend', 太虚剑雨: 'void_sword_rain', 剑意星盾: 'void_intent_aegis',
  玄冰镇狱印: 'skill_frost_prison', 焚天青莲斩: 'skill_fire_lotus', 周天星斗阵: 'skill_star_aegis', 凝元散: 'elixir_minor_tonic', 血啸扑咬: 'blood_howl_pounce',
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
    event.restoreMp = Number(text.match(/恢复灵力 [+]([0-9]+)/)?.[1] ?? 0)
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
  if (event.dodged) return result
  target.hp = Math.max(0, Math.min(target.maxHp, target.hp - event.damage + event.healHp))
  target.mp = Math.min(target.maxMp, target.mp + event.restoreMp)
  target.shield = Math.max(0, target.shield - event.shieldAbsorbed)
  if (event.buffCode) {
    const skill = state.skills.find(skill => skill.code === event.buffCode)
    const effect = skill?.effect as { shieldMaxHpRatio?: number } | undefined
    const ratio = effect?.shieldMaxHpRatio ?? (event.buffCode === 'azure_spirit_glow' ? .08 : event.buffCode === 'skill_qi_shield' ? .12 : 0)
    const rankPercent = 100 + 8 * (Math.min(4, skill?.level ?? 1) - 1)
    const rootPercent = target.spiritRoot === 'ICE' ? 112 : 100
    target.shield = Math.max(target.shield, Math.floor(target.maxHp * ratio * rankPercent * rootPercent / 10000))
    target.buffs = state[event.target].buffs.length ? state[event.target].buffs : target.buffs
  }
  return result
}
export function preloadBattleVfx(state: BattleSnapshot) {
  const codes = ['ATTACK', 'ENEMY_ATTACK', 'FLEE', 'blood_howl_pounce', 'stone_fist', 'mossy_stone_guard', 'antler_sword_wave', 'azure_spirit_glow',
    'skill_frost_prison', 'skill_fire_lotus', 'skill_star_aegis', 'leopard_thunder_pounce', 'leopard_arc_guard',
    'wyrm_sea_fire', 'wyrm_scale_mend', 'void_sword_rain', 'void_intent_aegis',
    ...state.skills.map(skill => skill.code), ...state.items.map(item => item.itemCode)]
  const frames = new Set(['vfx_shield_aura', 'vfx_shield_block', 'vfx_shield_end', 'vfx_heavy_hit', 'vfx_hit_spark'])
  codes.forEach(code => { const row = actionVfx[code]; if (row) [row.cast, row.release, row.impact, row.end].forEach(frame => { if (frame) frames.add(frame) }) })
  frames.forEach(frame => { const image = new Image(); image.src = '/assets/vfx/' + frame + '.png' })
}
