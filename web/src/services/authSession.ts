// Embedded game sessions must never borrow or overwrite a standalone account.
function storage(kind: 'localStorage' | 'sessionStorage') {
  const memory = new Map<string, string>()
  let backing: Storage | undefined
  try { backing = window[kind] } catch { /* Some iframe policies block Web Storage. */ }
  return {
    getItem(key: string) {
      try { if (backing) return backing.getItem(key) } catch { backing = undefined }
      return memory.get(key) ?? null
    },
    setItem(key: string, value: string) {
      memory.set(key, value)
      try { backing?.setItem(key, value) } catch { backing = undefined }
    },
    removeItem(key: string) {
      memory.delete(key)
      try { backing?.removeItem(key) } catch { backing = undefined }
    },
  }
}

export const tabStorage = storage('sessionStorage')
const standalone = storage('localStorage')
const embedded = window.self !== window.top
const platformKey = 'wangchen-platform'
let platform = embedded || tabStorage.getItem(platformKey) === '1'
export const isPlatformSession = () => platform
export function leavePlatform() {
  if (embedded) return
  clearSession()
  tabStorage.removeItem(platformKey)
  platform = false
}
const current = () => platform ? tabStorage : standalone
export const readToken = () => current().getItem('wangchen-token') ?? ''
export const readRole = () => current().getItem('wangchen-role') ?? 'PLAYER'
export function clearSession() {
  current().removeItem('wangchen-token')
  current().removeItem('wangchen-role')
}
export function saveSession(token: string, role: string, fromPlatform: boolean) {
  platform = embedded || fromPlatform
  if (platform) tabStorage.setItem(platformKey, '1')
  else tabStorage.removeItem(platformKey)
  current().setItem('wangchen-token', token)
  current().setItem('wangchen-role', role)
}

export type Launch = { sessionToken: string; gameId?: string } | { ticket: string; gameId: string }
let pending: Launch | undefined

/** Runs before Vue Router takes its initial history snapshot. */
export function captureLaunch() {
  const url = new URL(window.location.href)
  const query = url.searchParams
  const fragment = new URLSearchParams(url.hash.slice(1))
  const values = (name: string) => [...query.getAll(name), ...fragment.getAll(name)]
  const tickets = values('ly_ticket'), games = values('ly_game')
  if (!tickets.length && !games.length && url.pathname !== '/game') return
  history.replaceState(history.state, '', '/game')
  pending = undefined
  platform = true
  tabStorage.setItem(platformKey, '1')
  clearSession()
  if (tickets.length !== 1 || !tickets[0] || games.length > 1 || games[0] === '') return
  if (fragment.has('ly_ticket')) pending = { sessionToken: tickets[0], gameId: games[0] }
  else if (games.length === 1) pending = { ticket: tickets[0], gameId: games[0] }
}

export function takeLaunch() {
  const launch = pending
  pending = undefined
  return launch
}
