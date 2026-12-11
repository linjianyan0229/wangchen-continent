import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '../api'
import { useAuthStore, usePlayerStore } from '../stores/game'

export function usePlayerAction() {
  const busy = ref(false), error = ref(''), notice = ref('')
  const router = useRouter(), store = usePlayerStore()
  async function run(task: () => Promise<void>) {
    if (busy.value) return
    busy.value = true; error.value = ''; notice.value = ''
    try { await task() } catch (reason) {
      if (reason instanceof ApiError && reason.status === 401) {
        useAuthStore().clear(); store.player = null; await router.push('/login')
      } else error.value = reason instanceof Error ? reason.message : '此番行事未成，请稍后再试。'
    } finally { busy.value = false }
  }
  return { busy, error, notice, run }
}
