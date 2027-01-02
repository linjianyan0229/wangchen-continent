import type { PillUnavailableReason } from '../types'

export const pillStatus: Record<PillUnavailableReason, string> = {
  HIGHEST_REALM: '已达最高境界', REALM_TOO_LOW: '境界不足', INEFFECTIVE: '当前境界无效',
  RATE_CAPPED: '当前成功率已封顶', OUT_OF_STOCK: '库存不足',
}

export function percentagePoints(ratio: number) {
  return Number((ratio * 100).toFixed(2))
}
