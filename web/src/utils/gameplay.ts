import type { ItemData, OwnedItem, StatKey } from '../types'

export const statLabels: { key: StatKey; label: string }[] = [
  { key: 'maxHp', label: '气血上限' }, { key: 'maxMp', label: '灵力上限' },
  { key: 'atk', label: '攻击' }, { key: 'def', label: '防御' }, { key: 'spd', label: '身法' },
]
export const slotNames: Record<string, string> = { WEAPON: '武器', ARMOR: '护具', ACCESSORY: '饰物', ARTIFACT: '法宝' }
export function enhanceBonus(base: number, level = 0) {
  return base > 0 ? Math.max(level, Math.round(base * level * 0.08)) : 0
}
export function equipmentStat(item: OwnedItem | undefined, config: ItemData | undefined, stat: StatKey) {
  if (!item) return 0
  const base = config?.baseStats?.[stat] ?? 0
  return base + enhanceBonus(base, item.extraData?.enhanceLevel) + (item.extraData?.affixes ?? []).reduce((sum, affix) => sum + (affix.stat === stat ? affix.value : 0), 0)
}
export function statName(stat: string) { return statLabels.find(s => s.key === stat)?.label ?? '属性' }
export function signed(value: number) { return value > 0 ? `+${value}` : `${value}` }
export function percent(value: number) { return `${Number((value * 100).toFixed(1))}%` }
