import { computed, onBeforeUnmount, shallowRef, watch, type Ref } from 'vue'
import { api } from '../api'
import { usePlayerStore } from '../stores/game'
import type { BreakthroughPreview } from '../types'

export function useBreakthroughPreview() {
  const store = usePlayerStore()
  const playerState = computed(() => {
    const player = store.player
    return player && JSON.stringify([player.id, player.realmOrder, player.exp, player.spiritStones,
      player.idleSettledAt, player.activeTribulation?.id, player.items.map(i => [i.id, i.itemCode, i.status, i.quantity])])
  })
  const response = shallowRef<{ data: BreakthroughPreview; state: string | null }>()
  const preview = computed(() => response.value?.data ?? null)
  const fresh = computed(() => !!response.value && response.value.state === playerState.value)
  let request = 0
  function clear() { request++; response.value = undefined }
  async function load() {
    const serial = ++request, state = playerState.value
    const data = await api<BreakthroughPreview>('/v1/player/breakthrough-preview')
    if (serial === request && state === playerState.value) response.value = { data, state }
    return serial === request && state === playerState.value
  }
  onBeforeUnmount(clear)
  return { preview, playerState, fresh, clear, load }
}

// Use the same preview API for the furnace and inventory. Keep the static item
// description visible if its current effects cannot be fetched.
export function usePillDetails(code: Readonly<Ref<string | undefined>>) {
  const { preview, playerState, fresh, clear, load } = useBreakthroughPreview()
  const failed = shallowRef(false)
  let revision = 0
  watch([code, playerState], async ([current]) => {
    if (current && fresh.value) return
    const serial = ++revision
    clear()
    failed.value = false
    if (!current) return
    try { await load() } catch { if (serial === revision) failed.value = true }
  }, { immediate: true })
  const pill = computed(() => fresh.value ? preview.value?.pillOptions.find(p => p.code === code.value) : undefined)
  return { pill, failed }
}
