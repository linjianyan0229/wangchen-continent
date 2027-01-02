import type { BattleBuff, BattleItem, BattlePayload, BattleRewards, BattleSkill, BattleSnapshot, BattleStatus, BattleTurnEvent, BattleUnit } from '../../types/battle'
import { assetUrl } from '../../utils/assets'

export function record(value: unknown): BattlePayload {
  return value !== null && typeof value === 'object' && !Array.isArray(value) ? value as BattlePayload : {}
}
export function number(value: unknown, fallback = 0): number {
  return (typeof value === 'number' || typeof value === 'string') && value !== '' && Number.isFinite(Number(value)) ? Number(value) : fallback
}
export function text(value: unknown, fallback = ''): string {
  return typeof value === 'string' ? value : fallback
}
function list(value: unknown): unknown[] { return Array.isArray(value) ? value : [] }

/** Accept raw snapshots, REST data envelopes, and WS payload/snapshot envelopes. */
export function unwrapBattle(input: unknown): BattlePayload | null {
  let value = input
  for (let depth = 0; depth < 7; depth++) {
    if (value == null) return null
    const row = record(value)
    if (row.player != null || row.enemy != null || (row.status != null && (row.revision != null || row.accountDeleted === true))) return row
    const key = ['payload', 'data', 'snapshot', 'battleState', 'state', 'battle'].find(key => key in row)
    if (!key) return null
    value = row[key]
  }
  return null
}

function unit(input: unknown, previous: BattleUnit | undefined, enemy: boolean): BattleUnit {
  const row = { ...previous, ...record(input) }
  const maxHp = Math.max(1, number(row.maxHp, number(row.hp, 1)))
  const maxMp = Math.max(0, number(row.maxMp, number(row.mp)))
  return {
    ...row,
    spiritRoot: text(row.spiritRoot),
    unitId: String(row.unitId ?? (enemy ? 'enemy' : 'player')),
    name: text(row.name, enemy ? '妖兽' : '道友'),
    portrait: text(row.portrait, enemy ? '赤眼妖狼.png' : '青衫剑修.png'),
    hp: Math.max(0, Math.min(maxHp, number(row.hp, maxHp))), maxHp,
    mp: Math.max(0, Math.min(maxMp, number(row.mp))), maxMp,
    atk: number(row.atk), def: number(row.def), spd: number(row.spd), shield: Math.max(0, number(row.shield)),
    buffs: list(row.buffs).map(value => typeof value === 'string' ? { name: value } : record(value) as BattleBuff),
  }
}

export function normalizeBattle(input: unknown, battleId: string, previous?: BattleSnapshot | null): BattleSnapshot | null {
  const row = unwrapBattle(input)
  if (!row || (row.battleId != null && String(row.battleId) !== battleId)) return null
  const merged = { ...previous, ...row }
  const status = text(merged.status, 'ACTIVE').toUpperCase()
  const statuses: BattleStatus[] = ['ACTIVE', 'VICTORY', 'DEFEAT', 'FLED', 'EXPIRED']
  const skills: BattleSkill[] = list(merged.skills).map((value, index) => {
    const skill = record(value)
    return { ...skill, code: text(skill.code), name: text(skill.name, text(skill.code, '未名神通')),
      icon: text(skill.icon, '功法书卷.png'), slot: number(skill.slot, index + 1),
      level: Math.max(1, number(skill.level, 1)), proficiency: Math.max(0, number(skill.proficiency)),
      mpCost: Math.max(0, number(skill.mpCost)), cooldown: Math.max(0, number(skill.cooldown)),
      remainingCooldown: Math.max(0, number(skill.remainingCooldown)), description: text(skill.description) }
  }).filter(skill => skill.code && skill.slot >= 1 && skill.slot <= 4)
  const items: BattleItem[] = list(merged.items).map((value): BattleItem => {
    const item = record(value)
    return { ...item, itemId: number(item.itemId, NaN),
      itemCode: text(item.itemCode), name: text(item.name, text(item.itemCode, '丹药')),
      icon: text(item.icon, '回春灵符.png'), quantity: Math.max(0, number(item.quantity)),
      used: Math.max(0, number(item.used)), combatUseLimit: Math.max(0, number(item.combatUseLimit)),
      remainingCooldown: Math.max(0, number(item.remainingCooldown)) }
  }).filter(item => Number.isSafeInteger(item.itemId) && item.itemId > 0 && item.usableInBattle !== false)
  let rewards: BattleRewards | null = null
  if (merged.rewards != null) {
    const reward = record(merged.rewards)
    rewards = { ...reward, exp: number(reward.exp), spiritStones: number(reward.spiritStones ?? reward.stones), items: list(reward.items).map(record) }
  }
  return {
    ...merged, battleId, revision: Math.max(0, number(merged.revision)),
    status: statuses.includes(status as BattleStatus) ? status as BattleStatus : previous?.status ?? 'ACTIVE',
    round: Math.max(1, number(merged.round, 1)), regionCode: text(merged.regionCode),
    background: text(merged.background).trim() || '问道剑巅.webp',
    player: unit(row.player, previous?.player, false), enemy: unit(row.enemy, previous?.enemy, true),
    skills, items, rewards,
    // Events belong only to this revision. Never inherit them from an older snapshot.
    lastTurnEvents: Array.isArray(row.lastTurnEvents) ? row.lastTurnEvents.map(value => {
      const event = record(value)
      const attack = event.actor !== event.target && (event.kind === 'ATTACK' || event.kind === 'CAST_SKILL')
      const dodged = attack && event.dodged === true
      const selfEffect = event.effectTarget === event.actor && attack
      const applyEffect = !dodged || selfEffect
      return { seq: number(event.seq), actor: event.actor, target: event.target, kind: event.kind,
        ...(selfEffect ? { effectTarget: event.actor } : {}),
        ...(applyEffect && typeof event.shieldAfter === 'number' ? { shieldAfter: Math.max(0, event.shieldAfter) } : {}),
        actionCode: text(event.actionCode), actionName: text(event.actionName),
        dodged, crit: attack && !dodged && event.crit === true,
        damage: dodged ? 0 : Math.max(0, number(event.damage)), shieldAbsorbed: dodged ? 0 : Math.max(0, number(event.shieldAbsorbed)),
        shieldBroken: !dodged && event.shieldBroken === true, healHp: !applyEffect ? 0 : Math.max(0, number(event.healHp)),
        restoreMp: !applyEffect ? 0 : Math.max(0, number(event.restoreMp)), buffCode: applyEffect && typeof event.buffCode === 'string' ? event.buffCode : null,
        fleeSuccess: event.fleeSuccess === true, killed: !dodged && event.killed === true }
    }).filter(event => event.seq > 0 && ['player', 'enemy'].includes(String(event.actor))
      && ['player', 'enemy'].includes(String(event.target)) && ['ATTACK', 'CAST_SKILL', 'USE_ITEM', 'FLEE'].includes(String(event.kind)))
      .sort((a, b) => a.seq - b.seq) as BattleTurnEvent[] : undefined,
    recentLogs: list(merged.recentLogs).slice(-50).map(value => {
      const log = record(value)
      return { ...log, round: number(log.round, number(merged.round, 1)), text: typeof value === 'string' ? value : text(log.text) }
    }).filter(log => log.text),
    updatedAt: typeof merged.updatedAt === 'number' ? merged.updatedAt : text(merged.updatedAt),
  }
}

/** Portrait/icon values may be either filenames or public paths. */
export function battleAsset(value: unknown, folder: 'actors' | 'icons' | 'scenes', fallback: string): string {
  const source = text(value, fallback).trim() || fallback
  if (/^\/assets\//.test(source)) return assetUrl(source)
  if (/^\/(?!\/)/.test(source)) return source
  if (/^(?:assets\/)/.test(source)) return assetUrl(source)
  if (source.includes(':') || source.includes('..') || source.startsWith('//')) return assetUrl(folder + '/' + fallback)
  if (source.startsWith(folder + '/')) return assetUrl(source)
  return assetUrl(folder + '/' + source)
}

/** Each potion code owns one shortcut; use a stocked stack before an exhausted one. */
export function battleQuickItems(items: readonly BattleItem[]): BattleItem[] {
  const priority = (item: BattleItem) => /elixir_hp|heal|回春/.test(item.itemCode + item.name) ? 0
    : /elixir_mp|restore_mp|回灵/.test(item.itemCode + item.name) ? 1 : 2
  const byCode = new Map<string, BattleItem>()
  for (const item of items) {
    const previous = byCode.get(item.itemCode)
    if (!previous || (previous.quantity <= 0 && item.quantity > 0)) byCode.set(item.itemCode, item)
  }
  return [...byCode.values()].sort((a, b) => priority(a) - priority(b)).slice(0, 3)
}
