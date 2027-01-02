import type { Player, Region } from '../types'

export function idleCover(region?: Region) {
  return region?.idleCover || (region?.code !== 'wild_bluestone' && region?.background) || 'scenes/灵泉洞府.webp'
}

type IdleSnapshot = Pick<Player, 'idleSettledAt' | 'idleExpPerSec' | 'idleStonesPerSec' | 'maxOfflineSeconds'
  | 'idleServerTime' | 'idleReceivedAt'
  | 'idleExpRemainder' | 'idleStonesRemainder' | 'expBuffStartedAt' | 'expBuffUntil' | 'expBuffRatio'>

// Use the decimal representation of the JSON numbers to avoid crossing an integer
// boundary due to binary floating-point arithmetic in the preview.
function decimal(value: number) {
  const [mantissa, exponent = '0'] = String(value).split('e')
  const [whole, fractional = ''] = mantissa.split('.')
  const places = fractional.length - Number(exponent)
  const units = BigInt(whole + fractional)
  return places >= 0 ? [units, 10n ** BigInt(places)] as const : [units * 10n ** BigInt(-places), 1n] as const
}

function wholeReward(rate: number, seconds: number, remainder: number, boostedSeconds = 0, bonus = 0) {
  const [rateUnits, rateScale] = decimal(rate)
  const [bonusUnits, bonusScale] = decimal(bonus)
  const [remainderUnits, remainderScale] = decimal(remainder)
  const weightedSeconds = BigInt(seconds) * bonusScale + BigInt(boostedSeconds) * bonusUnits
  const scale = rateScale * bonusScale
  return Number((rateUnits * weightedSeconds * remainderScale + remainderUnits * scale) / (scale * remainderScale))
}

export function pendingIdleRewards(player: IdleSnapshot, localNow: number, region?: Pick<Region, 'idleExpPerSec' | 'idleStonesPerSec'>) {
  // Only elapsed time comes from the device. Counting from receipt is conservative
  // when a slow response arrives just before the next whole reward.
  const now = player.idleServerTime != null && player.idleReceivedAt != null
    ? player.idleServerTime + Math.max(0, localNow - player.idleReceivedAt)
    : localNow
  const settledAt = Date.parse(player.idleSettledAt)
  const maxSeconds = player.maxOfflineSeconds ?? 43_200
  const seconds = Number.isFinite(settledAt) ? Math.max(0, Math.min(maxSeconds, Math.floor((now - settledAt) / 1000))) : 0
  const start = Math.max(now - seconds * 1000, Date.parse(player.expBuffStartedAt ?? ''))
  const end = Math.min(now, Date.parse(player.expBuffUntil ?? ''))
  const boostedSeconds = end > start ? Math.min(seconds, Math.floor((end - start) / 1000)) : 0
  return {
    seconds,
    exp: wholeReward(player.idleExpPerSec ?? region?.idleExpPerSec ?? 0, seconds, player.idleExpRemainder ?? 0,
      boostedSeconds, player.expBuffRatio ?? 0),
    spiritStones: wholeReward(player.idleStonesPerSec ?? region?.idleStonesPerSec ?? 0, seconds, player.idleStonesRemainder ?? 0),
  }
}

export function idleSettlementMessage(rewards: { exp: number; spiritStones: number }) {
  return `收功归元。修为 +${rewards.exp}，灵石 +${rewards.spiritStones}。`
}
