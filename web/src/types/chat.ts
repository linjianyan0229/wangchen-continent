import type { Bundle } from '../types'
import { actorAvatarPath } from '../utils/assets'
import type { ApiResponseData, ApiSchema } from '../api/contracts'

export type ChatChannel = 'WORLD' | 'SYSTEM' | 'SECT' | 'TEAM'
// These fields are checked by chatMessage/onlinePayload before the UI consumes them.
// System messages have a null sender; Springdoc currently omits that nullability.
type HistoryMessage = NonNullable<ApiResponseData<'/api/chat/history', 'get'>>[number]
export type ChatMessage = Omit<Required<HistoryMessage>, 'channel' | 'senderId' | 'targetId'> & {
  channel: ChatChannel
  targetId?: number
  senderId: NonNullable<ApiSchema<'ChatMessage'>['senderId']> | null
}
export type OnlinePlayer = Required<ApiSchema<'OnlinePlayer'>>
export type OnlinePayload = Omit<Required<NonNullable<ApiResponseData<'/api/chat/online', 'get'>>>, 'players'> & {
  players: OnlinePlayer[]
}
export const unicodeLength = (value: string) => Array.from(value).length
export const chatRecord = (value: unknown): Record<string, unknown> => value != null && typeof value === 'object' && !Array.isArray(value) ? value as Record<string, unknown> : {}
export function chatMessage(value: unknown): ChatMessage | null {
  const row = chatRecord(value)
  if (!Number.isSafeInteger(row.id) || Number(row.id) <= 0 || (row.channel !== 'WORLD' && row.channel !== 'SYSTEM' && row.channel !== 'SECT' && row.channel !== 'TEAM')
    || typeof row.content !== 'string' || typeof row.senderName !== 'string' || typeof row.createdAt !== 'string') return null
  if ((row.channel === 'SECT' || row.channel === 'TEAM') ? !Number.isSafeInteger(row.targetId) || Number(row.targetId) <= 0 : row.targetId != null) return null
  if (row.senderId != null && (!Number.isSafeInteger(row.senderId) || Number(row.senderId) <= 0)) return null
  return { id: Number(row.id), channel: row.channel, senderId: row.senderId == null ? null : Number(row.senderId),
    ...((row.channel === 'SECT' || row.channel === 'TEAM') ? { targetId: Number(row.targetId) } : {}),
    senderName: row.senderName, content: row.content, createdAt: row.createdAt }
}
export function onlinePayload(value: unknown): OnlinePayload | null {
  const row = chatRecord(value)
  if (!Number.isSafeInteger(row.count) || Number(row.count) < 0 || !Array.isArray(row.players)) return null
  return { count: Number(row.count), players: row.players.filter((entry): entry is OnlinePlayer => {
    const player = chatRecord(entry)
    return Number.isSafeInteger(player.playerId) && typeof player.daoName === 'string' && typeof player.avatarCode === 'string'
      && typeof player.realmCode === 'string' && Number.isSafeInteger(player.realmOrder) && typeof player.regionCode === 'string'
  }) }
}
export function onlinePlayerDisplay(player: OnlinePlayer, bundle: Bundle | null) {
  return { ...player, realmName: bundle?.realms.find(realm => realm.code === player.realmCode)?.name ?? player.realmCode,
    regionName: bundle?.regions.find(region => region.code === player.regionCode)?.name ?? player.regionCode,
    avatar: actorAvatarPath(player.avatarCode) }
}
