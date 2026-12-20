import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { api } from '../api'
import { useChatStore } from './chat'
import { usePlayerStore } from './game'
import type { GameEnvelope } from '../services/gameSocket'
import type { Team, Raid, Lobby, Invite } from '../types/raid'

export const useRaidStore = defineStore('raid', () => {
  const chat = useChatStore(),
    player = usePlayerStore()
  const lobby = ref<Lobby>({ teams: [], myTeam: null, pendingInvites: [], progress: [] })
  const loaded = ref(false)
  const team = computed(() => lobby.value.myTeam)
  const raid = ref<Raid | null>(null),
    open = ref(false),
    busy = ref(false),
    error = ref('')
  const invitation = ref<Invite | null>(null)
  const active = computed(() => raid.value?.status === 'ACTIVE')
  let version = 0,
    generation = 0,
    raidVersion = 0,
    dismissed = ''
  function setTeam(next: Team | null) {
    lobby.value.myTeam = next
    chat.setTeam(next?.teamId ?? null)
    if (next) {
      invitation.value = null
      lobby.value.pendingInvites = []
    }
  }
  async function refresh() {
    const request = ++version
    try {
      const data = await api<Lobby>('/team/lobby')
      if (request !== version) return
      if (!loaded.value) error.value = ''
      lobby.value = data
      loaded.value = true
      setTeam(data.myTeam)
      if (invitation.value && !data.pendingInvites.some((i) => i.inviteId === invitation.value?.inviteId))
        invitation.value = null
    } catch (e) {
      if (request === version) error.value = (e as Error).message
    }
  }
  function acceptRaid(next: Raid) {
    const current = raid.value
    if (next.raidId === dismissed || (current?.raidId === next.raidId && current.revision >= next.revision)) return
    if (!next.members.some((m) => m.playerId === player.player?.id)) return
    raidVersion++
    raid.value = next
    if (next.raidId !== current?.raidId || next.status !== 'ACTIVE') {
      open.value = true
      invitation.value = null
      void player.refresh().catch(() => {})
      void refresh()
    }
  }
  async function restore() {
    const request = ++raidVersion
    try {
      const snapshot = await api<Raid | null>('/raid/current')
      if (request !== raidVersion) return
      if (snapshot) acceptRaid(snapshot)
      else if (active.value) {
        raid.value = null
        open.value = false
        void player.refresh().catch(() => {})
        void refresh()
      }
    } catch (e) {
      if (request === raidVersion) error.value = (e as Error).message
    }
  }
  function receive(frame: GameEnvelope) {
    if (frame.type === 'RAID_UPDATE' && frame.payload) acceptRaid(frame.payload as Raid)
    if (frame.type === 'TEAM_UPDATE') {
      version++
      setTeam((frame.payload as Team | null) ?? null)
      void refresh()
    }
    if (frame.type === 'TEAM_INVITE' && !team.value) {
      invitation.value = frame.payload as Invite
      void refresh()
    }
  }
  async function run(task: () => Promise<unknown>) {
    if (busy.value) return false
    const epoch = generation
    busy.value = true
    error.value = ''
    try {
      await task()
      if (epoch !== generation) return false
      await refresh()
      return epoch === generation
    } catch (e) {
      if (epoch === generation) {
        error.value = (e as Error).message
        void refresh()
      }
      return false
    } finally {
      if (epoch === generation) busy.value = false
    }
  }
  async function respond(id: number, accept: boolean) {
    const ok = await run(() => api(`/team/invite/${id}/respond`, { accept }))
    if (ok) invitation.value = null
    return ok
  }
  function close() {
    open.value = false
    if (raid.value && !active.value) {
      dismissed = raid.value.raidId
      raid.value = null
    }
  }
  function reset() {
    generation++
    version++
    raidVersion++
    dismissed = ''
    raid.value = null
    open.value = false
    invitation.value = null
    error.value = ''
    busy.value = false
    loaded.value = false
    lobby.value = { teams: [], myTeam: null, pendingInvites: [], progress: [] }
    chat.setTeam(null)
  }
  return {
    lobby,
    loaded: computed(() => loaded.value),
    team,
    raid,
    open,
    active,
    invitation,
    busy,
    error,
    refresh,
    run,
    respond,
    restore,
    receive,
    acceptRaid,
    close,
    reset,
  }
})
