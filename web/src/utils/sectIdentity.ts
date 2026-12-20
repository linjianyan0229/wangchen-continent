const badges: Record<string, { title: string; icon: string }> = {
  JUNIOR_ALCHEMIST: { title: '初级炼丹师', icon: 'icon_badge_alchemist_jr.png' },
  INTERMEDIATE_ALCHEMIST: { title: '中级炼丹师', icon: 'icon_badge_alchemist_mid.png' },
  SENIOR_ALCHEMIST: { title: '高级炼丹师', icon: 'icon_badge_alchemist_sr.png' },
}
export const alchemist = (rank?: string) => rank ? badges[rank] : undefined
export function sectIdentity({ sectName, sectTitle, alchemyRank }: { sectName: string; sectTitle: string; alchemyRank?: string }) {
  const name = sectName || '散修'
  const title = alchemist(alchemyRank)?.title
  if (title && name === '散修') return name + ' - ' + title
  const role = sectTitle || '无门无派'
  if (title) return name + ' - ' + role.split('·')[0] + '·' + title
  return name === '散修' && role.startsWith('散修 - ') ? role : name + ' - ' + role
}
