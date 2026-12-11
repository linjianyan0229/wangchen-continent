import type { Player } from '../types'

export function recoverySeconds(player: Pick<Player, 'staminaRecoverySeconds'>): number {
  const seconds = player.staminaRecoverySeconds
  return Number.isFinite(seconds) && seconds > 0 ? seconds : 12
}
export function recoveredStamina(player: Player, now: number): number {
  const elapsed = Math.max(0, now - (Date.parse(player.staminaUpdatedAt) || now))
  return Math.min(player.maxStamina, player.stamina + Math.floor(elapsed / (recoverySeconds(player) * 1000)))
}
export function nextStaminaSeconds(player: Player, now: number): number {
  const interval = recoverySeconds(player) * 1000
  const elapsed = Math.max(0, now - (Date.parse(player.staminaUpdatedAt) || now))
  return Math.ceil((interval - elapsed % interval) / 1000)
}
export function staminaRecoveryText(player: Player): string {
  const seconds = recoverySeconds(player)
  return `精力每分钟恢复 ${Number((60 / seconds).toFixed(2))} 点（每 ${seconds} 秒 +1）`
}
