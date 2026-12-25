const badges: Record<string, { title: string; icon: string }> = {
  JUNIOR_ALCHEMIST: { title: '初级炼丹师', icon: 'icon_badge_alchemist_jr.png' },
  INTERMEDIATE_ALCHEMIST: { title: '中级炼丹师', icon: 'icon_badge_alchemist_mid.png' },
  SENIOR_ALCHEMIST: { title: '高级炼丹师', icon: 'icon_badge_alchemist_sr.png' },
}
export const alchemist = (rank?: string) => rank ? badges[rank] : undefined
export function sectIdentity({ sectName, sectTitle, alchemyRank }: { sectName: string; sectTitle: string; alchemyRank?: string }) {
  const name = sectName?.trim() || '散修'
  const title = alchemist(alchemyRank)?.title
  const prefix = `${name} - `
  if (title && name === '散修') return prefix + title
  let role = sectTitle?.trim() || ''
  while (role.startsWith(name)) {
    const suffix = role.slice(name.length).trimStart()
    if (!/^[-—–·]/.test(suffix)) break
    role = suffix.slice(1).trimStart()
  }
  const identity = prefix + (role || '无门无派')
  if (!title) return identity
  return identity.replace(/\s*·\s*[初中高]级炼丹师$/, '') + ' · ' + title
}
