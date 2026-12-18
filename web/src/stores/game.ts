import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { api } from '../api'
import type { AuthResult, Bundle, Player } from '../types'
import { hasPlayerDied } from '../services/playerDeath'

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem('wangchen-token') ?? '')
  const role = ref(localStorage.getItem('wangchen-role') ?? 'PLAYER')
  async function login(username: string, password: string) {
    const result = await api<AuthResult>('/auth/login', { username, password })
    useExploreStore().logs = []
    usePlayerStore().player = null
    token.value = result.tokenValue; role.value = result.role
    localStorage.setItem('wangchen-token', result.tokenValue)
    localStorage.setItem('wangchen-role', result.role)
    return result
  }
  function clear(preserveJourney = false) { token.value = ''; role.value = 'PLAYER'; localStorage.removeItem('wangchen-token'); localStorage.removeItem('wangchen-role'); if (!preserveJourney && !hasPlayerDied()) useExploreStore().logs = [] }
  async function logout() { try { await api('/auth/logout', {}) } finally { clear(); if (!hasPlayerDied()) usePlayerStore().player = null } }
  return { token, role, login, logout, clear }
})
export const useGameDataStore = defineStore('game-data', () => {
  const bundle = ref<Bundle | null>(null)
  async function load(force = false) { if (force || !bundle.value) bundle.value = await api<Bundle>('/game-data/bundle') }
  return { bundle, load }
})
export const usePlayerStore = defineStore('player', () => {
  const player = ref<Player | null>(null)
  const realm = computed(() => useGameDataStore().bundle?.realms.find(r => r.code === player.value?.realmCode))
  async function refresh() {
    if (hasPlayerDied()) return
    const token = localStorage.getItem('wangchen-token')
    const next = await api<Player>('/player/me')
    if (!hasPlayerDied() && token === localStorage.getItem('wangchen-token')) player.value = next
  }
  return { player, realm, refresh }
})
export const useExploreStore = defineStore('explore', () => {
  const logs = ref<{ id: number; time: string; text: string }[]>([])
  function log(text: string) {
    if (hasPlayerDied()) return
    logs.value.push({ id: Date.now() + Math.random(), time: new Date().toLocaleTimeString('zh-CN', { hour12: false }), text })
    if (logs.value.length > 200) logs.value.shift()
  }
  const codexOpen = ref(false), regionRevision = ref(0)
  const characters = computed(() => {
    const player = usePlayerStore().player, bundle = useGameDataStore().bundle
    return (bundle?.npcs ?? []).map(npc => {
      // Characters with story progress pre-dating encounter counters have already met the protagonist.
      const known = bundle?.storyLines.some(line => line.npcCode === npc.code && line.chapters.some(c => player?.storyFlags?.[c.flag]))
      return { ...npc, count: Math.max(player?.metNpcs?.[npc.code] ?? 0, known ? 1 : 0) }
    })
  })
  const met = computed(() => characters.value.filter(n => n.count).length + '/' + characters.value.length)
  return { logs, log, characters, met, codexOpen, regionRevision }
})
