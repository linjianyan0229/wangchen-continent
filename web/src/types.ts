import type { IdleResult, ApiSchema } from './api/contracts'
export type { IdleResult } from './api/contracts'

export interface Stats { maxHp: number; maxMp: number; atk: number; def: number; spd: number }
export type StatKey = keyof Stats
export type Rarity = 'COMMON' | 'UNCOMMON' | 'RARE' | 'EPIC' | 'LEGENDARY'
export interface Realm {
  code: string; name: string; order: number; expRequired: number; breakthroughRate: number; baseStats: Stats
  breakthroughStones?: number; pillBonusCap?: number; failureExpLossRatio?: number
  tribulation?: { name: string; totalWaves: number; baseDamage: number; increment: number; pillBonusCap?: number }
}
export interface Region { code: string; name: string; type: 'OPEN_WORLD' | 'SECRET_REALM'; requiredRealmOrder: number; idleExpPerSec: number; idleStonesPerSec: number; exploreStaminaCost: number; background: string; idleCover?: string; teamUnlockRule?: { minTeamSize: number; keyItemCode?: string }; description: string; unlocked?: boolean; reason?: string }
export interface ItemAffix { code: string; name: string; stat: StatKey; value: number }
export interface ItemData extends Pick<ApiSchema<'ItemDefinition'>, 'setCode'> { code: string; name: string; icon: string; category: string; rarity?: Rarity; recycleStones?: number; description: string; equipSlot?: string; requiredRealmOrder?: number; baseStats?: Partial<Stats>; specialEffects?: Record<string, number | boolean>; affixPool?: { code: string; name: string; stat: StatKey; min: number; max: number; weight?: number }[]; learnsSkillCode?: string; useEffect?: { type: string; flatAmount?: number; flatHp?: number; flatMp?: number; reviveRatio?: number; maxHpRatio?: number; maxMpRatio?: number; value?: number; ratio?: number; durationHours?: number; maxHours?: number; durationRounds?: number; damageReduction?: number; shieldMaxHpRatio?: number; attackReduction?: number; spdBonusRatio?: number; critBonus?: number; maxUseCount?: number; stats?: Partial<Stats> }; breakthroughBonus?: number; breakthroughTier?: number; combatUseLimit?: number; combatCooldown?: number; usableInRaid?: boolean; usableInBattle?: boolean; usableInTribulation?: boolean }
export interface SkillData { targetScope?: string; code: string; name: string; icon: string; type: string; rarity?: Rarity; description: string; mpCost: number; cooldown: number; damageMultiplier?: number; unlockRealmOrder: number; passiveBonus?: { idleExpMultiplier?: number; idleStonesMultiplier?: number; maxHpFlat?: number; maxMpFlat?: number; atkFlat?: number; defFlat?: number; spdFlat?: number }; effect?: { type: string; shieldMaxHpRatio?: number; damageReduction?: number; durationRounds?: number; attackBonus?: number; attackReduction?: number; critBonus?: number; bonusCritChance?: number; rootCritMultiplier?: number; defIgnoreRatio?: number; spdBonusRatio?: number; healMaxHpRatio?: number; restoreMpRatio?: number; healTarget?: string; shieldRoot?: string; recoveryRoot?: string; rootShieldBonusRatio?: number; rootRecoveryBonusRatio?: number } }
export type NpcProfile = Required<ApiSchema<'NpcProfile'>>
export type StoryChapter = Required<ApiSchema<'StoryChapter'>>
export type StoryLine = Omit<Required<ApiSchema<'StoryLine'>>, 'chapters'> & { chapters: StoryChapter[] }
export type FallenEntry = Required<ApiSchema<'FallenEntry'>>
export type FallenRanking = Omit<Required<ApiSchema<'FallenRanking'>>, 'entries'> & { entries: FallenEntry[] }
export type TributeResult = Required<ApiSchema<'TributeResult'>>
interface RegionEvent { regionCode: string; monsterCode?: string; alternateMonster?: { monsterCode: string }; choices?: Choice[]; rewards?: Choice['rewards'] }
interface Monster { code: string; drops: { itemCode: string }[] }
export type SetBonus = Required<ApiSchema<'SetBonus'>>
export type EquipmentSet = Required<Pick<ApiSchema<'EquipmentSet'>, 'code' | 'name'>> & { bonuses: SetBonus[] }
export interface Bundle { bosses: import('./types/raid').BossData[]; soloDungeons: SoloDungeon[]; versionHash: string; npcs: NpcProfile[]; storyLines: StoryLine[]; events: RegionEvent[]; monsters: Monster[]; realms: Realm[]; regions: Region[]; items: ItemData[]; sets: EquipmentSet[]; skills: SkillData[] }
export interface OwnedItem { id: number; itemCode: string; category: string; quantity: number; status: string; equipSlot: string | null; extraData?: { affixes?: ItemAffix[]; enhanceLevel?: number; enhanceBlessing?: number; pendingAffixes?: ItemAffix[] | null } }
export interface OwnedSkill { id: number; skillCode: string; level: number; proficiency: number; isMainCultivation: boolean; combatSlot: number | null }
type PlayerIdleFields = Pick<IdleResult, 'exp' | 'spiritStones' | 'stamina' | 'maxStamina' | 'staminaUpdatedAt' | 'idleRegionCode' | 'idleSettledAt'>
  & { idleServerTime?: number; idleReceivedAt?: number }
  & Partial<Pick<IdleResult, 'idleExpPerSec' | 'idleStonesPerSec' | 'idleExpRemainder' | 'idleStonesRemainder' | 'maxOfflineSeconds'>>
export interface Player extends Stats, PlayerIdleFields { expBuffStartedAt?: string | null; expBuffUntil?: string | null; expBuffRatio?: number; activeTribulation?: TribulationSession | null; id: number; daoName: string; avatarCode: string; spiritRoot: string; realmCode: string; realmOrder: number; hp: number; mp: number; staminaRecoverySeconds: number; sectName: string; sectTitle: string; alchemyRank: string; mutedUntil: string | null; vitalsUpdatedAt: string; items: OwnedItem[]; skills: OwnedSkill[]; elixirUsage?: Record<string, number>; metNpcs?: Record<string, number>; storyFlags?: Record<string, boolean>; unlockedRegions: Region[] }
export type RankingEntry = Required<ApiSchema<'RankingEntry'>>
export type RankingResult = Omit<Required<ApiSchema<'RankingResponse'>>, 'myRank' | 'entries'> & { myRank: RankingEntry | null; entries: RankingEntry[] }
export type RankingType = 'REALM' | 'POWER' | 'TOWER' | 'CONTRIBUTION'
export type TowerStatus = Omit<Required<ApiSchema<'TowerStatus'>>, 'nextGuardPreview' | 'weekRankingTop10'> & {
  nextGuardPreview: Required<ApiSchema<'GuardPreview'>> | null
  weekRankingTop10: Required<ApiSchema<'WeekRank'>>[]
}
export interface ReplayEvent { actor: 'player' | 'enemy'; actionName: string; dodged: boolean; crit: boolean; damage: number; shieldAbsorbed: number; healHp: number; restoreMp: number; shieldAfter?: number }
export type ReplayRound = Omit<Required<ApiSchema<'BattleRound'>>, 'events'> & { events: ReplayEvent[] }
export interface SoloDungeon {
  code: string
  name: string
  description: string
  background: string
  requiredRealmOrder: number
  staminaCost: number
  dailyFreeAttempts: number
  dailyExtraLimit: number
  extraPassItemCode: string
  maxRoundsPerWave: number
  boss: { name: string; title: string; portrait: string; baseStats: Pick<Stats, 'maxHp' | 'atk' | 'def' | 'spd'> }
  waves: { name: string; scale: number }[]
  rewards: { expRange: [number, number]; spiritStonesRange: [number, number]; drops: (SoloDungeonDropRange & { chance: number; broadcast?: boolean })[] }
  firstClearMail: { spiritStones: number; items: SoloDungeonReward['items'] }
}
interface SoloDungeonDropRange { itemCode: string; quantityRange: [number, number] }
export interface SoloDungeonProgress {
  firstCleared: boolean
  bestRounds: number | null
  totalClears: number
  dailyAttempts: number
  dailyExtra: number
  dailyLimit: number
  passOwned: number
}
export interface SoloDungeonStatus { dungeon: SoloDungeon; progress: SoloDungeonProgress }
export interface SoloDungeonReward { exp: number; spiritStones: number; items: { itemCode: string; quantity: number }[] }
export interface SoloDungeonResult {
  dungeonCode: string
  victory: boolean
  sweep: boolean
  wavesCleared: number
  rounds: number
  waves: { name: string; victory: boolean; rounds: number; battleLog: ReplayRound[] }[]
  rewards: SoloDungeonReward
  firstClear: boolean
  progress: SoloDungeonProgress
}
export interface SoloDungeonLog extends Pick<SoloDungeonResult, 'dungeonCode' | 'victory' | 'sweep' | 'wavesCleared' | 'rounds' | 'rewards'> {
  id: number
  createdAt: string
}
export type TowerResult = Omit<Required<ApiSchema<'TowerResult'>>, 'battleLog' | 'rewards'> & {
  battleLog: ReplayRound[]; rewards: { spiritStones?: number; exp?: number; items?: { itemCode: string; quantity: number }[] }
}
export type TowerLog = Required<ApiSchema<'TowerLog'>>
export type DuelResult = Omit<Required<ApiSchema<'DuelResult'>>, 'winnerId' | 'battleLog'> & { winnerId: number | null; battleLog: ReplayRound[] }
export type DuelLog = DuelResult & Pick<Required<ApiSchema<'DuelLog'>>, 'challengerId' | 'defenderId' | 'createdAt'>
export type SermonStatus = Required<ApiSchema<'SermonStatus'>>
export type SermonResult = Required<ApiSchema<'SermonResult'>>
export type PillUnavailableReason = 'HIGHEST_REALM' | 'REALM_TOO_LOW' | 'INEFFECTIVE' | 'RATE_CAPPED' | 'OUT_OF_STOCK'
export interface BreakthroughPillPreview {
  code: string; name: string; owned: number; bonus: number; requiredRealmOrder: number
  available: boolean; unavailableReason: PillUnavailableReason | null
  effectivePills: number; maxPills: number; firstDoseBonus: number; effectiveBonusCap: number
  shieldMaxHpRatio: number; rates: number[]
}
export interface BreakthroughPreview { breakthroughStones: number; requiresTribulation: boolean; pillOptions: BreakthroughPillPreview[]; currentRealm: Realm; nextRealm: Realm | null; expRequired: number; baseRate: number; rateCap: number; pillBonus: number; pillsOwned: number; ready: boolean; actionLocked: boolean; failureExpLoss: number; stats: Stats | null }
export interface BreakthroughResult { success: boolean; message: string; realmCode: string; expLost: number; expSpent: number; pillsUsed: number; successRate: number; unlockedRegions: { code: string; name: string }[]; player: Player }
export interface MessageResult { message: string }
export interface AuthResult { tokenName: string; tokenValue: string; userId: number; role: string; hasPlayer: boolean }
export interface Choice { code: string; text: string; outcomeText?: string; costStones?: number; rewards?: { exp: number; spiritStones: number; items: { itemCode: string; quantity: number }[] } }
export interface TribulationSession { id: string; revision: number; name: string; wave: number; totalWaves: number; shield: number; talismanUsed: number; healUsed: number; fromRealmOrder: number; expiresAt: string; wardResistance: number }
export interface TribulationResult { active: TribulationSession | null; outcome?: string; message?: string; accountDeleted: boolean; deathSummary?: unknown; waveDamage?: number; shieldAbsorbed?: number }
export interface PendingEvent { code?: string; eventCode?: string; name?: string; text: string; choices: Choice[]; regionCode?: string; npcCode?: string; npcName?: string; npcTitle?: string; npcPortrait?: string; storyLine?: string; storyChapter?: number; storyLineName?: string }

