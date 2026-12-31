import type { ApiSchema } from '../api/contracts'

export type Team = Omit<Required<ApiSchema<'TeamSnapshot'>>, 'members' | 'activeRaidId'> & {
  members: Required<ApiSchema<'Member'>>[]
  activeRaidId?: string
}
export type Invite = Required<ApiSchema<'Invite'>>
export type RaidLog = Required<ApiSchema<'RaidLog'>>
export interface Lobby {
  teams: Team[]
  myTeam: Team | null
  progress: Required<ApiSchema<'Progress'>>[]
  pendingInvites: Invite[]
}
export interface BossData {
  code: string
  regionCode: string
  name: string
  title: string
  portrait: string
  skills: { vfxCode: string }[]
  recommendedRealmOrder: number
  rewards: { drops: { itemCode: string; chance: number }[] }
}
export type Slot = Omit<Required<ApiSchema<'Slot'>>, 'config'> & {
  config: {
    code: string
    name: string
    icon: string
    description: string
    slot?: number
    mpCost?: number
    combatUseLimit?: number
    useEffect?: { type: string }
  }
}
export type Ally = Omit<Required<ApiSchema<'Combatant'>>, 'skills' | 'items'> & { skills: Slot[]; items: Slot[] }
export type Raid = Omit<Required<ApiSchema<'Snapshot'>>, 'members' | 'boss' | 'settlement' | 'telegraph'> & {
  members: Ally[]
  boss: Omit<Required<ApiSchema<'Boss'>>, 'config'> & { config: BossData }
  telegraph?: string
  settlement?: {
    ranking: Required<ApiSchema<'Score'>>[]
    reward?: { exp: number; spiritStones: number; drops: Required<ApiSchema<'Drop'>>[] }
  }
}
