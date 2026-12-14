import type { Rarity } from '../types'

export const RARITIES = {
  COMMON: { name: '凡品', color: '#9ea89e', stones: 15 },
  UNCOMMON: { name: '灵品', color: '#5fd195', stones: 45 },
  RARE: { name: '玄品', color: '#5cb8ff', stones: 120 },
  EPIC: { name: '地品', color: '#c988ff', stones: 320 },
  LEGENDARY: { name: '天品', color: '#ffcf66', stones: 800 },
} as const

type Graded = { rarity?: unknown } | undefined
export function rarityCode(value: Graded): Rarity {
  const code = String(value?.rarity ?? '').toUpperCase()
  return Object.prototype.hasOwnProperty.call(RARITIES, code) ? code as Rarity : 'COMMON'
}
export function rarityLabel(value: Graded) { return RARITIES[rarityCode(value)].name }
export function rarityStyle(value: Graded) { return { '--rarity-color': RARITIES[rarityCode(value)].color } }
