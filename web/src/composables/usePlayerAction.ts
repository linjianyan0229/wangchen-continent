import { onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ApiError } from '../api'
import { useAuthStore, usePlayerStore } from '../stores/game'
import { hasPlayerDied, holdBattleForDeath } from '../services/playerDeath'
import { gameSocket, isAuthError } from '../services/gameSocket'

export function usePlayerAction() {
  const busy = ref(false), error = ref(''), notice = ref('')
  const router = useRouter(), store = usePlayerStore()
  let disposed = false
  onBeforeUnmount(() => { disposed = true })
  async function run(task: () => Promise<void>) {
    if (disposed || busy.value || hasPlayerDied()) return
    const token = localStorage.getItem('wangchen-token')
    busy.value = true; error.value = ''; notice.value = ''
    try { await task() } catch (reason) {
      if (disposed || hasPlayerDied() || token !== localStorage.getItem('wangchen-token')) return
      if (reason instanceof ApiError && (isAuthError(reason.status) || isAuthError(reason.code)) && holdBattleForDeath()) {
        gameSocket.revoke(); error.value = '会话已中断，正在等候最终战况。'; return
      }
      if (reason instanceof ApiError && (isAuthError(reason.status) || isAuthError(reason.code))) {
        useAuthStore().clear(); store.player = null; await router.push('/login')
      } else error.value = reason instanceof Error ? reason.message : '此番行事未成，请稍后再试。'
    } finally { busy.value = false }
  }
  return { busy, error, notice, run }
}
