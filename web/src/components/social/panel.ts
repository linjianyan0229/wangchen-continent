import { onBeforeUnmount, onMounted, ref } from 'vue'
import { gameSocket } from '../../services/gameSocket'
import type { ApiSchema } from '../../api/contracts'

// Controller records always serialize their fields. JsonNode snapshots stay unknown.
export type Row<K extends keyof import('../../types/openapi.generated').components['schemas']> = Required<ApiSchema<K>>
export const amount = (n: number) => n.toLocaleString('zh-CN')
export const stamp = (s: string) => new Date(s).toLocaleString('zh-CN', {
  month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false,
})
export function remaining(expires: string, now: number) {
  const seconds = Math.ceil((Date.parse(expires) - now) / 1000)
  if (seconds <= 0) return '已到期'
  const hours = Math.floor(seconds / 3600), minutes = Math.floor(seconds / 60) % 60
  if (hours >= 24) return Math.floor(hours / 24) + '天' + hours % 24 + '小时'
  if (hours) return hours + '小时' + minutes + '分'
  return minutes + '分' + seconds % 60 + '秒'
}

// Serialize reads with writes. A burst of notifications during an action needs just one trailing read.
export function usePanel(load: () => Promise<void>, events: string[]) {
  const busy = ref(false), loading = ref(false), error = ref(''), notice = ref('')
  const now = ref(Date.now())
  let dirty = false, disposed = false, actionFailed = false
  let timer: number, debounce: number
  const message = (e: unknown) => e instanceof Error ? e.message : '连接中断，请稍后刷新。'
  async function refresh() {
    if (disposed) return
    if (busy.value || loading.value) { dirty = true; return }
    loading.value = true
    dirty = false
    if (!actionFailed) error.value = ''
    try { await load() } catch (e) { error.value = message(e) }
    finally {
      loading.value = false
      if (dirty) queue()
    }
  }
  function queue() {
    clearTimeout(debounce)
    if (!disposed) debounce = window.setTimeout(() => refresh(), 180)
  }
  async function act(task: () => Promise<void>) {
    if (busy.value || loading.value || disposed) return
    busy.value = true
    error.value = notice.value = ''
    actionFailed = false
    try { await task() } catch (e) { actionFailed = true; error.value = message(e) }
    finally {
      busy.value = false
      if (dirty) queue()
    }
  }
  function visible() {
    if (!document.hidden) { now.value = Date.now(); queue() }
  }
  const unsubscribe = gameSocket.subscribe(({ type }) => { if (events.includes(type)) queue() })
  const offStatus = gameSocket.onStatusChange(state => { if (state === 'connected') queue() })
  onMounted(() => {
    void refresh()
    timer = window.setInterval(() => { now.value = Date.now() }, 1000)
    document.addEventListener('visibilitychange', visible)
  })
  onBeforeUnmount(() => {
    disposed = true
    clearInterval(timer); clearTimeout(debounce)
    unsubscribe(); offStatus()
    document.removeEventListener('visibilitychange', visible)
  })
  function reload() { actionFailed = false; return refresh() }
  return { busy, loading, error, notice, refresh: reload, act, now }
}
