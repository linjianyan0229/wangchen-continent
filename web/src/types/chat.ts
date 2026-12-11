import type { Bundle } from '../types'
import type { ApiResponseData, ApiSchema } from '../api/contracts'

export type ChatChannel = 'WORLD' | 'SYSTEM'
// These fields are checked by chatMessage/onlinePayload before the UI consumes them.
// System messages have a null sender; Springdoc currently omits that nullability.
type HistoryMessage = NonNullable<ApiResponseData<'/api/chat/history', 'get'>>[number]
export type ChatMessage = Omit<Required<HistoryMessage>, 'channel' | 'senderId'> & {
  channel: ChatChannel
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
  if (!Number.isSafeInteger(row.id) || Number(row.id) <= 0 || !['WORLD', 'SYSTEM'].includes(String(row.channel))
    || typeof row.content !== 'string' || typeof row.senderName !== 'string' || typeof row.createdAt !== 'string') return null
  return { id: Number(row.id), channel: row.channel as ChatChannel, senderId: row.senderId == null ? null : Number(row.senderId),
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
    avatar: '/assets/actors/' + player.avatarCode.replace('actor_', 'avatar_') + '.png' }
}
