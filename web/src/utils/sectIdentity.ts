export function sectIdentity({ sectName, sectTitle }: { sectName: string; sectTitle: string }) {
  const name = sectName || '散修'
  return name === '散修' && sectTitle?.startsWith('散修 - ') ? sectTitle : name + ' - ' + (sectTitle || '无门无派')
}
