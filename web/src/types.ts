import type { IdleResult, ApiSchema } from './api/contracts'
export type { IdleResult } from './api/contracts'

export interface Stats { maxHp: number; maxMp: number; atk: number; def: number; spd: number }
export type StatKey = keyof Stats
export interface Realm { code: string; name: string; order: number; expRequired: number; breakthroughRate: number; baseStats: Stats }
export interface Region { code: string; name: string; type: 'OPEN_WORLD' | 'SECRET_REALM'; requiredRealmOrder: number; idleExpPerSec: number; idleStonesPerSec: number; exploreStaminaCost: number; background: string; description: string; unlocked?: boolean; reason?: string }
export interface ItemAffix { code: string; name: string; stat: StatKey; value: number }
export interface ItemData { code: string; name: string; icon: string; category: string; description: string; equipSlot?: string; baseStats?: Partial<Stats>; affixPool?: { code: string; name: string; stat: StatKey; min: number; max: number }[]; learnsSkillCode?: string; useEffect?: { type: string; flatAmount?: number; maxHpRatio?: number; maxMpRatio?: number; value?: number; durationRounds?: number }; breakthroughBonus?: number }
export interface SkillData { code: string; name: string; icon: string; type: string; description: string; mpCost: number; cooldown: number; unlockRealmOrder: number; passiveBonus?: { idleExpMultiplier?: number; idleStonesMultiplier?: number; maxMpFlat?: number } }
export interface Bundle { versionHash: string; realms: Realm[]; regions: Region[]; items: ItemData[]; skills: SkillData[] }
export interface OwnedItem { id: number; itemCode: string; category: string; quantity: number; status: string; equipSlot: string | null; extraData?: { affixes?: ItemAffix[] } }
export interface OwnedSkill { id: number; skillCode: string; level: number; proficiency: number; isMainCultivation: boolean; combatSlot: number | null }
type PlayerIdleFields = Pick<IdleResult, 'exp' | 'spiritStones' | 'stamina' | 'maxStamina' | 'staminaUpdatedAt' | 'idleRegionCode' | 'idleSettledAt'>
  & Partial<Pick<IdleResult, 'idleExpPerSec' | 'idleStonesPerSec' | 'maxOfflineSeconds'>>
export interface Player extends Stats, PlayerIdleFields { id: number; daoName: string; avatarCode: string; spiritRoot: string; realmCode: string; realmOrder: number; hp: number; mp: number; staminaRecoverySeconds: number; sectName: string; sectTitle: string; alchemyRank: string; mutedUntil: string | null; vitalsUpdatedAt: string; items: OwnedItem[]; skills: OwnedSkill[]; unlockedRegions: Region[] }
export type RankingEntry = Required<ApiSchema<'RankingEntry'>>
export type RankingResult = Omit<Required<ApiSchema<'RankingResponse'>>, 'myRank' | 'entries'> & { myRank: RankingEntry | null; entries: RankingEntry[] }
export interface BreakthroughPreview { currentRealm: Realm; nextRealm: Realm | null; expRequired: number; baseRate: number; pillBonus: number; pillsOwned: number; ready: boolean; failureExpLoss: number; stats: Stats | null }
export interface BreakthroughResult { success: boolean; message: string; realmCode: string; expLost: number; expSpent: number; pillsUsed: number; successRate: number; unlockedRegions: { code: string; name: string }[]; player: Player }
export interface MessageResult { message: string }
export interface AuthResult { tokenName: string; tokenValue: string; userId: number; role: string; hasPlayer: boolean }
export interface Choice { code: string; text: string }
export interface PendingEvent { code?: string; eventCode?: string; name?: string; text: string; choices: Choice[]; regionCode?: string }

