/** Server-owned battle data. Extra payload fields remain available during integration. */
export interface BattlePayload { [key: string]: unknown }
export type BattleStatus = 'ACTIVE' | 'VICTORY' | 'DEFEAT' | 'FLED' | 'EXPIRED'
export type BattleActionType = 'ATTACK' | 'CAST_SKILL' | 'USE_ITEM' | 'FLEE'
export type BattleConnection = 'idle' | 'connecting' | 'connected' | 'reconnecting' | 'offline' | 'unauthenticated' | 'closed' | 'dead'
export interface DeathSummary {
  daoName: string; realmName: string; regionName: string; killerName: string; diedAt: string
  cause?: 'TRIBULATION'; tribulationName?: string; wavesSurvived?: number; totalWaves?: number
}

export interface BattleBuff extends BattlePayload {
  code?: string
  name?: string
  description?: string
  remainingRounds?: number
}
export interface BattleUnit extends BattlePayload {
  unitId: string
  spiritRoot?: string
  name: string
  portrait: string
  hp: number
  maxHp: number
  mp: number
  maxMp: number
  atk: number
  def: number
  spd: number
  shield: number
  buffs: BattleBuff[]
}
export interface BattleSkill extends BattlePayload {
  code: string
  name: string
  icon: string
  slot: number
  level?: number
  proficiency?: number
  mpCost: number
  /** Configured duration; readiness is determined by remainingCooldown. */
  cooldown: number
  remainingCooldown: number
  description: string
}
export interface BattleItem extends BattlePayload {
  itemId: number
  itemCode: string
  name: string
  icon: string
  quantity: number
  used: number
  combatUseLimit: number
  remainingCooldown: number
}
export interface BattleLog extends BattlePayload { round: number; text: string }
export type BattleSide = 'player' | 'enemy'
export interface BattleTurnEvent {
  seq: number
  actor: BattleSide
  target: BattleSide
  effectTarget?: BattleSide
  shieldAfter?: number
  kind: BattleActionType
  actionCode: string
  actionName: string
  dodged: boolean
  crit: boolean
  damage: number
  shieldAbsorbed: number
  shieldBroken: boolean
  healHp: number
  restoreMp: number
  buffCode: string | null
  fleeSuccess: boolean
  killed: boolean
}
export interface BattleRewardItem extends BattlePayload {
  itemCode?: string
  name?: string
  icon?: string
  quantity?: number
}
export interface BattleRewards extends BattlePayload {
  exp: number
  spiritStones: number
  items: BattleRewardItem[]
}
export interface BattleSnapshot extends BattlePayload {
  accountDeleted?: boolean
  substituteSaved?: boolean
  savedHp?: number
  deathSummary?: DeathSummary
  deathSummaryIncomplete?: boolean
  battleId: string
  revision: number
  status: BattleStatus
  round: number
  regionCode: string
  background: string
  player: BattleUnit
  enemy: BattleUnit
  skills: BattleSkill[]
  items: BattleItem[]
  recentLogs: BattleLog[]
  lastTurnEvents?: BattleTurnEvent[]
  rewards: BattleRewards | null
  updatedAt: string | number
}
export interface BattleAction extends BattlePayload {
  battleId: string
  expectedRevision: number
  actionType: BattleActionType
  skillCode?: string
  itemId?: number
  targetUnitId?: string
}
export interface BattleEnvelope<T = unknown> extends BattlePayload {
  type: string
  reqId?: string
  ts?: number
  readonly aiNotice?: string
  payload?: T
}
