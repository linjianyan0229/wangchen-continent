<script setup lang="ts">
import { sceneVideoEnabled } from '../composables/usePreferences'
import { computed, onBeforeUnmount, ref } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { percent, signed, statLabels } from '../utils/gameplay'
import type { BreakthroughPreview, BreakthroughResult } from '../types'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'

defineProps<{ disabled?: boolean }>()
const emit = defineEmits<{ resolved: [] }>()
const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, run } = usePlayerAction()
const open = ref(false), preview = ref<BreakthroughPreview | null>(null), pillCount = ref(0), outcome = ref<BreakthroughResult | null>(null), flash = ref(false)
const nextRealm = computed(() => data.bundle?.realms.filter(r => r.order > (store.player?.realmOrder ?? 0)).sort((a, b) => a.order - b.order)[0])
const highest = computed(() => !!data.bundle && !nextRealm.value)
const ready = computed(() => !highest.value && (store.player?.exp ?? 0) >= (store.realm?.expRequired ?? Infinity))
const maxPills = computed(() => Math.min(100, preview.value?.pillsOwned ?? 0))
const rate = computed(() => Math.max(0, Math.min(1, (preview.value?.baseRate ?? 0) + pillCount.value * (preview.value?.pillBonus ?? 0))))
const ascending = ref(false)
let ascendTimer: ReturnType<typeof setTimeout> | undefined
let flashTimer: ReturnType<typeof setTimeout> | undefined
function setPills(event: Event) {
  const value = Number((event.target as HTMLInputElement).value)
  pillCount.value = Math.min(maxPills.value, Math.max(0, Number.isFinite(value) ? Math.floor(value) : 0))
  ;(event.target as HTMLInputElement).value = String(pillCount.value)
}
async function loadPreview() {
  preview.value = await api<BreakthroughPreview>('/player/breakthrough-preview')
  pillCount.value = Math.min(pillCount.value, maxPills.value)
}
async function show() {
  open.value = true; outcome.value = null; preview.value = null; pillCount.value = 0
  await run(async () => { await loadPreview(); await store.refresh() })
}
async function submit() {
  if (!preview.value?.ready || !preview.value.nextRealm || !Number.isInteger(pillCount.value) || pillCount.value < 0 || pillCount.value > maxPills.value || outcome.value?.success) return
  await run(async () => {
    const result = await api<BreakthroughResult>('/player/breakthrough', { pillCount: pillCount.value })
    outcome.value = result; store.player = result.player
    const realm = data.bundle?.realms.find(r => r.code === result.realmCode)?.name ?? '新的境界'
    journal.log(result.success ? `破境功成，晋入${realm}。消耗修为 ${result.expSpent}，破境丹 ${result.pillsUsed} 颗。` : `破境未成。${result.message} 损失修为 ${result.expLost}，消耗破境丹 ${result.pillsUsed} 颗。`)
    if (result.unlockedRegions.length) journal.log(`山海新启：${result.unlockedRegions.map(r => r.name).join('、')}已解锁。`)
    if (result.success) {
      if (sceneVideoEnabled.value) {
        ascending.value = true
        clearTimeout(ascendTimer)
        ascendTimer = setTimeout(() => { ascending.value = false }, 3000)
      }
      flash.value = true; clearTimeout(flashTimer); flashTimer = setTimeout(() => { flash.value = false }, 1100)
    }
    emit('resolved')
    await store.refresh()
    if (!result.success) { pillCount.value = 0; await loadPreview() }
  })
}
onBeforeUnmount(() => { clearTimeout(flashTimer); clearTimeout(ascendTimer) })
</script>
<style scoped>
.ascend-film { position: fixed; inset: 0; width: 100%; height: 100%; object-fit: cover; z-index: 150; pointer-events: none; mix-blend-mode: screen; animation: ascend 3s ease-out both; }
@keyframes ascend { 0%,100% { opacity: 0; } 18%,68% { opacity: .85; } }
</style>

<template>
  <PixelButton tone="gold" class="breakthrough-trigger" :class="{ 'breakthrough-ready': ready }" :disabled="disabled || busy || highest" @click="show">{{ highest ? '已达最高境界' : '突破境界' }}</PixelButton>
  <Teleport to="body">
    <video v-if="ascending && sceneVideoEnabled" class="ascend-film" aria-hidden="true" autoplay muted playsinline @error="ascending = false">
      <source src="/assets/video/fx-breakthrough-ascend.webm" type="video/webm" />
      <source src="/assets/video/fx-breakthrough-ascend.mp4" type="video/mp4" />
    </video><div v-if="flash" class="breakthrough-flash" aria-hidden="true"><i></i><b>破 境</b></div></Teleport>
  <PixelModal v-if="open" title="叩问仙途 · 境界突破" :dismissible="!busy" @close="open = false">
    <div v-if="outcome" class="breakthrough-outcome" :class="{ 'outcome-success': outcome.success }" role="status">
      <h3>{{ outcome.success ? '破境功成' : '破境未成，且养道心' }}</h3><p>{{ outcome.message }}</p>
      <p>{{ outcome.success ? `消耗修为 ${outcome.expSpent}` : `损失修为 ${outcome.expLost}` }} · 消耗破境丹 {{ outcome.pillsUsed }} 颗</p>
      <p v-if="outcome.unlockedRegions.length" class="unlocked-regions">山海新启 · {{ outcome.unlockedRegions.map(r => r.name).join('、') }}已解锁</p>
    </div>
    <template v-if="preview && !outcome?.success">
      <div class="breakthrough-path"><span>{{ preview.currentRealm.name }}</span><b>→</b><strong>{{ preview.nextRealm?.name ?? '已至此世巅峰' }}</strong></div>
      <template v-if="preview.nextRealm">
        <div class="breakthrough-facts"><p>突破所需修为 <b>{{ preview.expRequired }}</b></p><p>当前修为 <b>{{ store.player?.exp ?? 0 }}</b></p><p>基础成功率 <b>{{ percent(preview.baseRate) }}</b></p><p>失败损失修为 <b>{{ preview.failureExpLoss }}</b></p></div>
        <div class="pill-picker"><img src="/assets/icons/icon_elixir_breakthrough.png" alt="" /><label>使用破境丹<input type="number" min="0" :max="maxPills" step="1" :value="pillCount" :disabled="busy || !preview.pillsOwned" @input="setPills" /></label><span>持有 {{ preview.pillsOwned }} 颗<br />每颗 +{{ percent(preview.pillBonus) }}</span></div>
        <p class="breakthrough-rate">本次成功率 <strong>{{ percent(rate) }}</strong><span>最高 100%</span></p>
        <div v-if="preview.stats && store.player" class="table-scroll"><table class="stat-table"><caption>突破后的属性预览（含装备与主修）</caption><thead><tr><th>属性</th><th>当前</th><th>突破后</th><th>变化</th></tr></thead><tbody><tr v-for="stat in statLabels" :key="stat.key"><th>{{ stat.label }}</th><td>{{ store.player[stat.key] }}</td><td>{{ preview.stats[stat.key] }}</td><td :class="{ 'stat-gain': preview.stats[stat.key] > store.player[stat.key], 'stat-loss': preview.stats[stat.key] < store.player[stat.key] }">{{ signed(preview.stats[stat.key] - store.player[stat.key]) }}</td></tr></tbody></table></div>
        <p v-if="!preview.ready" class="detail-muted">修为尚缺 {{ Math.max(0, preview.expRequired - (store.player?.exp ?? 0)) }}，可先收功结算或继续修行。</p>
        <div class="dialog-actions"><PixelButton tone="gold" :disabled="busy || !preview.ready" @click="submit">{{ busy ? '凝气叩关…' : outcome ? '再次叩关' : '凝气突破' }}</PixelButton><PixelButton :disabled="busy" @click="open = false">且再修行</PixelButton></div>
      </template>
      <p v-else>当前已达最高境界，静候新的仙途。</p>
    </template>
    <p v-else-if="!outcome" class="detail-muted">{{ busy ? '推演破境机缘…' : '暂未取得突破预览。' }}</p>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
    <div v-if="!preview && !busy && !outcome" class="dialog-actions"><PixelButton @click="run(loadPreview)">重新推演</PixelButton></div>
    <div v-if="outcome?.success" class="dialog-actions"><PixelButton tone="gold" @click="open = false">再赴山海</PixelButton></div>
  </PixelModal>
</template>
