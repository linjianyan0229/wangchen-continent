<script setup lang="ts">
import { sceneVideoEnabled } from '../composables/usePreferences'
import { assetUrl } from '../utils/assets'
import { computed, onBeforeUnmount, ref, useId } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { percent, signed, statLabels } from '../utils/gameplay'
import type { BreakthroughPreview, BreakthroughResult, TribulationResult } from '../types'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'

defineProps<{ disabled?: boolean }>()
const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, run } = usePlayerAction()
const open = ref(false), preview = ref<BreakthroughPreview | null>(null), pillCount = ref(0), outcome = ref<BreakthroughResult | null>(null), flash = ref(false)
const nextRealm = computed(() => data.bundle?.realms.filter(r => r.order > (store.player?.realmOrder ?? 0)).sort((a, b) => a.order - b.order)[0])
const highest = computed(() => !!data.bundle && !nextRealm.value)
const ready = computed(() => !highest.value && (store.player?.spiritStones ?? 0) >= (store.realm?.breakthroughStones ?? 0)
  && (store.player?.exp ?? 0) >= (store.realm?.expRequired ?? Infinity))
const pillCode = ref('elixir_breakthrough'), useWard = ref(false)
const pillPickerId = useId()
const selectedPill = computed(() => preview.value?.pillOptions.find(p => p.code === pillCode.value))
const wardCode = ref('')
const wards = computed(() => (data.bundle?.items ?? [])
  .filter(i => i.usableInTribulation && i.useEffect?.type === 'THUNDER_WARD' && (i.requiredRealmOrder ?? 1) <= (store.player?.realmOrder ?? 0))
  .map(config => ({ config, item: store.player?.items.find(i => i.itemCode === config.code && i.status === 'BAG' && i.quantity > 0) })))
const ward = computed(() => wards.value.find(w => w.config.code === wardCode.value) ?? wards.value.find(w => w.item) ?? wards.value[0])
type Pill = BreakthroughPreview['pillOptions'][number]
function eligible(pill: Pill) { return pill.bonus > 0 && pill.requiredRealmOrder <= (preview.value?.currentRealm.order ?? 0) }
const pillConfig = computed(() => data.bundle?.items.find(i => i.code === pillCode.value))
const shieldRatio = computed(() => pillConfig.value?.useEffect?.shieldMaxHpRatio ?? 0)
const maxPills = computed(() => selectedPill.value && eligible(selectedPill.value) ? Math.min(100, selectedPill.value.owned) : 0)
const missingResources = computed(() => {
  if (!preview.value || !store.player) return ''
  const exp = preview.value.expRequired - store.player.exp
  const stones = preview.value.breakthroughStones - store.player.spiritStones
  return [exp > 0 ? `修为尚缺 ${exp}` : '', stones > 0 ? `灵石尚缺 ${stones}` : ''].filter(Boolean).join('，')
})
const rateCap = computed(() => {
  const order = preview.value?.currentRealm.order ?? 1
  return order <= 3 ? 1 : order <= 14 ? .90 : .85
})
const rate = computed(() => Math.min(rateCap.value,
  (preview.value?.baseRate ?? 0) + Math.min(preview.value?.currentRealm.pillBonusCap ?? 1, pillCount.value * (selectedPill.value?.bonus ?? 0))))
const ascending = ref(false)
let ascendTimer: ReturnType<typeof setTimeout> | undefined
let flashTimer: ReturnType<typeof setTimeout> | undefined
function setPills(event: Event) {
  const value = Number((event.target as HTMLInputElement).value)
  pillCount.value = Math.min(maxPills.value, Math.max(0, Number.isFinite(value) ? Math.floor(value) : 0))
  ;(event.target as HTMLInputElement).value = String(pillCount.value)
}
async function loadPreview() {
  preview.value = await api<BreakthroughPreview>('/v1/player/breakthrough-preview')
  const available = preview.value.pillOptions.filter(eligible)
  if (!selectedPill.value || !eligible(selectedPill.value) || !selectedPill.value.owned) {
    pillCode.value = (available.find(pill => pill.owned > 0) ?? available[0])?.code ?? 'elixir_breakthrough'
    pillCount.value = 0
  }
  pillCount.value = Math.min(pillCount.value, maxPills.value)
}
async function show() {
  open.value = true; outcome.value = null; preview.value = null; pillCount.value = 0; pillCode.value = 'elixir_breakthrough'; useWard.value = false; wardCode.value = ''
  await run(async () => { await loadPreview(); await store.refresh() })
}
async function submit() {
  if (store.player?.activeTribulation || !preview.value?.ready || !preview.value.nextRealm || !Number.isInteger(pillCount.value) || pillCount.value < 0 || pillCount.value > maxPills.value || outcome.value?.success) return
  await run(async () => {
    if (preview.value?.requiresTribulation) {
      const result = await api<TribulationResult>('/v1/player/tribulation/start', { pillCount: pillCount.value, pillCode: pillCode.value, ...(useWard.value && ward.value?.item ? { wardPillItemId: ward.value.item.id } : {}) })
      if (result.message) journal.log(result.message)
      await store.refresh()
      if (result.active) open.value = false
      else { useWard.value = false; error.value = result.message ?? '叩关未成'; pillCount.value = 0; await loadPreview() }
      return
    }
    const result = await api<BreakthroughResult>('/v1/player/breakthrough', { pillCount: pillCount.value, pillCode: pillCode.value })
    outcome.value = result; store.player = result.player
    const realm = data.bundle?.realms.find(r => r.code === result.realmCode)?.name ?? '新的境界'
    journal.log(result.success ? `破境功成，晋入${realm}。消耗修为 ${result.expSpent}，破境丹 ${result.pillsUsed} 颗。` : result.message)
    if (result.unlockedRegions.length) journal.log(`山海新启：${result.unlockedRegions.map(r => r.name).join('、')}已解锁。`)
    if (result.success) {
      if (sceneVideoEnabled.value) {
        ascending.value = true
        clearTimeout(ascendTimer)
        ascendTimer = setTimeout(() => { ascending.value = false }, 3000)
      }
      flash.value = true; clearTimeout(flashTimer); flashTimer = setTimeout(() => { flash.value = false }, 1100)
    }
    await store.refresh()
    if (!result.success) { pillCount.value = 0; await loadPreview() }
  })
}
onBeforeUnmount(() => { clearTimeout(flashTimer); clearTimeout(ascendTimer) })
</script>
<style scoped>
.breakthrough-path { padding-block: 8px; }
.breakthrough-facts { row-gap: 4px; margin-block: 10px; }
.pill-picker { display: grid; grid-template-columns: 44px max-content minmax(0, 1fr) 66px auto; gap: 8px; padding-block: 8px; }
.pill-picker > img { width: 44px; height: 44px; }
.pill-picker .pill-select { position: relative; min-width: 0; }
.pill-select::after {
  content: ''; position: absolute; top: 50%; right: 10px; transform: translateY(-50%);
  border-inline: 5px solid transparent; border-top: 6px solid currentColor; pointer-events: none;
}
.pill-picker select {
  appearance: none; width: 100%; min-width: 0; padding: 6px 28px 6px 8px; white-space: nowrap;
  color: #3d3321; background: #ede2c7; border: 1px solid #9c8659; font-size: 12px; letter-spacing: 0;
}
.pill-picker input { width: 100%; margin-top: 0; min-height: 38px; }
.pill-picker .pill-bonus { line-height: 1.5; white-space: nowrap; }
@media (forced-colors: active) {
  .pill-picker select { appearance: auto; padding-right: 4px; }
  .pill-select::after { display: none; }
}
@media (max-width: 700px) {
  .pill-picker { grid-template-columns: 38px minmax(0, 1fr) 64px; }
  .pill-picker > img { width: 38px; height: 38px; }
  .pill-picker .pill-bonus { grid-column: 3; grid-row: 1; justify-self: end; }
  .pill-picker .pill-select { grid-column: 1 / 3; }
}
.modal-wrap .breakthrough-rate { margin-top: 8px; line-height: 1.5; }
.table-scroll { margin-block: 8px; }
.stat-table caption { padding-bottom: 5px; }
.stat-table th, .stat-table td { padding-block: 5px; }
.dialog-actions { margin-top: 12px; }
.pill-picker > span, .breakthrough-rate > span, .detail-muted { color:#604723; }
@media (min-width: 701px) {
  .modal-wrap .breakthrough-facts p, .modal-wrap .detail-muted, .modal-wrap .error-text { line-height: 1.5; }
  .modal-wrap .error-text { margin-top: 6px; }
  .pill-picker + .detail-muted { margin-top: 4px; }
  :global(.modal-wrap:has(.breakthrough-path) .modal-heading) { padding-bottom: 8px; margin-bottom: 10px; }
}
.ward-option { display:flex; align-items:center; gap:8px; min-height:44px; color:#49371c; font-size:12px; line-height:1.7; letter-spacing:0; }
.ward-option input[type="checkbox"] { width:18px; height:18px; flex:none; padding:0; margin:0; box-shadow:none; accent-color:#295942; }
.ascend-film { position: fixed; inset: 0; width: 100%; height: 100%; object-fit: cover; z-index: 150; pointer-events: none; mix-blend-mode: screen; animation: ascend 3s ease-out both; }
@keyframes ascend { 0%,100% { opacity: 0; } 18%,68% { opacity: .85; } }
</style>

<template>
  <PixelButton tone="gold" class="breakthrough-trigger" :class="{ 'breakthrough-ready': ready }" :disabled="disabled || busy || highest || !!store.player?.activeTribulation" @click="show">{{ highest ? '已达最高境界' : '突破境界' }}</PixelButton>
  <Teleport to="body">
    <video v-if="ascending && sceneVideoEnabled" class="ascend-film" aria-hidden="true" autoplay muted playsinline @error="ascending = false">
      <source :src="assetUrl('video/破境飞升特效.webm')" type="video/webm" />
      <source :src="assetUrl('video/破境飞升特效.mp4')" type="video/mp4" />
    </video><div v-if="flash" class="breakthrough-flash" aria-hidden="true"><i></i><b>破 境</b></div></Teleport>
  <PixelModal v-if="open" title="叩问仙途 · 境界突破" :dismissible="!busy" @close="open = false">
    <div v-if="outcome" class="breakthrough-outcome" :class="{ 'outcome-success': outcome.success }" role="status">
      <h3>{{ outcome.success ? '破境功成' : '且养道心' }}</h3><p>{{ outcome.message }}</p>
      <p v-if="outcome.success">消耗修为 {{ outcome.expSpent }} · 消耗破境丹 {{ outcome.pillsUsed }} 颗</p>
      <p v-if="outcome.unlockedRegions.length" class="unlocked-regions">山海新启 · {{ outcome.unlockedRegions.map(r => r.name).join('、') }}已解锁</p>
    </div>
    <template v-if="preview && !outcome?.success">
      <div class="breakthrough-path"><span>{{ preview.currentRealm.name }}</span><b>→</b><strong>{{ preview.nextRealm?.name ?? '已至此世巅峰' }}</strong></div>
      <template v-if="preview.nextRealm">
        <div class="breakthrough-facts"><p>突破所需修为 <b>{{ preview.expRequired }}</b></p><p>叩关灵石 <b>{{ preview.breakthroughStones }} / 持有 {{ store.player?.spiritStones }}</b></p><p>当前修为 <b>{{ store.player?.exp ?? 0 }}</b></p><p>基础成功率 <b>{{ percent(preview.baseRate) }}</b></p><p>失败损失修为 <b>{{ preview.failureExpLoss }}</b></p></div>
        <div class="pill-picker">
          <img :src="assetUrl('icons/' + (pillConfig?.icon ?? '破境丹.png'))" alt="" />
          <label :for="pillPickerId">破境丹药</label>
          <span class="pill-select">
            <select :id="pillPickerId" v-model="pillCode" aria-label="选择破境丹药" :disabled="busy" @change="pillCount = 0">
              <option v-for="pill in preview.pillOptions" :key="pill.code" :value="pill.code" :disabled="!eligible(pill)">{{ pill.name }}（{{ !pill.bonus ? '当前无效' : !eligible(pill) ? '境界不足' : `持有 ${pill.owned}` }}）</option>
            </select>
          </span>
          <input type="number" aria-label="破境丹药数量" min="0" :max="maxPills" step="1" :value="pillCount" :disabled="busy || !maxPills" @input="setPills" />
          <span class="pill-bonus">每颗 +{{ percent(selectedPill?.bonus ?? 0) }}<br />最多生效 +{{ percent(preview.currentRealm.pillBonusCap ?? 1) }}<template v-if="(selectedPill?.bonus ?? 0) > (preview.currentRealm.pillBonusCap ?? 1)"><br />单颗即达上限</template></span>
        </div>
        <p v-if="preview.requiresTribulation && shieldRatio > 0" class="detail-muted">服用{{ selectedPill?.name }}后，开场获得最大气血 {{ percent(shieldRatio) }} 的护盾，多颗不叠加护盾。</p>
        <template v-if="preview.requiresTribulation">
          <p class="error-text">{{ preview.currentRealm.order === 4 ? '叩关成功后进入天劫，重伤会损伤道基。' : '叩关成功后立即进入天劫！无替劫灵偶时，致命雷击将永久删号。可主动散功保命。' }}</p>
          <label v-if="ward" class="ward-option">
            <input v-model="useWard" type="checkbox" :disabled="!ward.item || busy" />
            <span>服用{{ ward.config.name }}（持有 {{ ward.item?.quantity ?? 0 }}）· 全场雷伤 −{{ percent(ward.config.useEffect?.value ?? 0) }}</span>
          </label>
          <select v-if="wards.length > 1" aria-label="选择避雷丹" :value="ward?.config.code" :disabled="busy"
            @change="wardCode = ($event.target as HTMLSelectElement).value">
            <option v-for="w in wards" :key="w.config.code" :value="w.config.code" :disabled="!w.item">{{ w.config.name }} ×{{ w.item?.quantity ?? 0 }}</option>
          </select>
        </template>
        <p class="breakthrough-rate">本次成功率 <strong>{{ percent(rate) }}</strong><span>加成上限 {{ percent(preview.currentRealm.pillBonusCap ?? 1) }} · 总上限 {{ percent(rateCap) }}</span></p>
        <div v-if="preview.stats && store.player" class="table-scroll"><table class="stat-table"><caption>突破后的属性预览（含装备与主修）</caption><thead><tr><th>属性</th><th>当前</th><th>突破后</th><th>变化</th></tr></thead><tbody><tr v-for="stat in statLabels" :key="stat.key"><th>{{ stat.label }}</th><td>{{ store.player[stat.key] }}</td><td>{{ preview.stats[stat.key] }}</td><td :class="{ 'stat-gain': preview.stats[stat.key] > store.player[stat.key], 'stat-loss': preview.stats[stat.key] < store.player[stat.key] }">{{ signed(preview.stats[stat.key] - store.player[stat.key]) }}</td></tr></tbody></table></div>
        <p v-if="missingResources" class="detail-muted">{{ missingResources }}，可先收功结算或继续修行。</p>
        <div class="dialog-actions"><PixelButton tone="gold" :disabled="busy || !preview.ready" @click="submit">{{ busy ? '凝气叩关…' : outcome ? '再次叩关' : preview.requiresTribulation ? '凝气引劫' : '凝气突破' }}</PixelButton><PixelButton :disabled="busy" @click="open = false">且再修行</PixelButton></div>
      </template>
      <p v-else>当前已达最高境界，静候新的仙途。</p>
    </template>
    <p v-else-if="!outcome" class="detail-muted">{{ busy ? '推演破境机缘…' : '暂未取得突破预览。' }}</p>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
    <div v-if="!preview && !busy && !outcome" class="dialog-actions"><PixelButton @click="run(loadPreview)">重新推演</PixelButton></div>
    <div v-if="outcome?.success" class="dialog-actions"><PixelButton tone="gold" @click="open = false">再赴山海</PixelButton></div>
  </PixelModal>
</template>
