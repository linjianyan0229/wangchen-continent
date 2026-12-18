import { shallowReadonly, shallowRef } from 'vue'
import type { BattleSnapshot, DeathSummary } from '../types/battle'
import { normalizeBattle, record, text, unwrapBattle } from '../components/battle/battleSnapshot'

const terminal = shallowRef<BattleSnapshot | null>(null)
let lastBattle: BattleSnapshot | null = null
let context: Partial<DeathSummary> & { avatarCode?: string } = {}
export const playerDeath = shallowReadonly(terminal)
export const hasPlayerDied = () => terminal.value !== null
// Authentication may disappear before the server's final battle frame is delivered.
export const holdBattleForDeath = () => hasPlayerDied() || lastBattle?.status === 'ACTIVE'
export const isDeathSnapshot = (state: unknown) => {
  const row = unwrapBattle(state)
  return row?.status === 'DEFEAT' && row.accountDeleted === true && !row.substituteSaved
}
export function rememberDeathContext(value: typeof context) { context = { ...value } }
export function rememberBattle(state: BattleSnapshot) {
  if (terminal.value) return
  if (lastBattle?.battleId === state.battleId && (state.revision < lastBattle.revision || (lastBattle.status !== 'ACTIVE' && state.status === 'ACTIVE'))) return
  lastBattle = state
}
export function forgetBattle() { if (!terminal.value) lastBattle = null }

/** A 4410 close is authoritative even if the final frame did not reach the browser. */
export function capturePlayerDeath(input?: unknown): BattleSnapshot {
  const raw = unwrapBattle(input)
  if (!raw && terminal.value) return terminal.value
  const summary = record(raw?.deathSummary)
  const tribulation = summary.cause === 'TRIBULATION' || (!raw && context.cause === 'TRIBULATION')
  const previous = terminal.value ?? (tribulation ? null : lastBattle)
  const deathSummary: DeathSummary = {
    daoName: text(summary.daoName) || previous?.deathSummary?.daoName || context.daoName || previous?.player.name || '道号未详',
    realmName: text(summary.realmName) || previous?.deathSummary?.realmName || context.realmName || '境界未详',
    regionName: text(summary.regionName) || (tribulation ? '天劫之下' : '') || previous?.deathSummary?.regionName || context.regionName || '陨落地区未详',
    killerName: text(summary.killerName) || (tribulation ? '天雷' : '') || previous?.deathSummary?.killerName || previous?.enemy.name || '致命妖兽未详',
    diedAt: text(summary.diedAt) || previous?.deathSummary?.diedAt || '',
    ...(tribulation ? {
      cause: 'TRIBULATION' as const, tribulationName: text(summary.tribulationName) || context.tribulationName,
      wavesSurvived: typeof summary.wavesSurvived === 'number' ? summary.wavesSurvived : undefined,
      totalWaves: typeof summary.totalWaves === 'number' ? summary.totalWaves : context.totalWaves,
    } : {}),
  }
  if (raw && terminal.value && (!raw.revision || Number(raw.revision) <= terminal.value.revision)
    && ['daoName', 'realmName', 'regionName', 'killerName', 'diedAt'].every(key => summary[key] === record(terminal.value?.deathSummary)[key])) return terminal.value
  const battleId = text(raw?.battleId) || previous?.battleId || 'player-death'
  const state = normalizeBattle({ ...raw, battleId, status: 'DEFEAT', accountDeleted: true, deathSummary,
    deathSummaryIncomplete: !raw || !['daoName', 'realmName', 'regionName', 'killerName', 'diedAt'].every(key => text(summary[key])),
    ...(!raw || tribulation ? { player: { ...previous?.player, name: deathSummary.daoName, portrait: previous?.player.portrait || context.avatarCode, hp: 0 } } : {}),
  }, battleId, tribulation ? null : previous)!
  terminal.value = state
  localStorage.removeItem('wangchen-token')
  localStorage.removeItem('wangchen-role')
  return state
}

/** Only the explicit reincarnation action releases the terminal view. */
export function resetPlayerDeath() { terminal.value = null; lastBattle = null; context = {} }
