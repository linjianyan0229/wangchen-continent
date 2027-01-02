<script setup lang="ts">
import { sceneVideoEnabled } from '../composables/usePreferences'
import { assetUrl } from '../utils/assets'
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { useBreakthroughPreview } from '../composables/useBreakthroughPreview'
import { idleSettlementMessage, pendingIdleRewards } from '../utils/idleRewards'
import { pillStatus } from '../utils/breakthroughPills'
import { percent, signed, statLabels } from '../utils/gameplay'
import type { IdleResult, BreakthroughResult, TribulationResult } from '../types'
import PillEffectDetails from './PillEffectDetails.vue'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'

const props = defineProps<{ disabled?: boolean; now: number }>()
const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, run } = usePlayerAction()
const { preview, playerState, fresh, load, clear } = useBreakthroughPreview()
const open = ref(false), pillCount = ref(0), outcome = ref<BreakthroughResult | null>(null), flash = ref(false)
const needsRefresh = ref(false), settling = ref(false)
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
const pillConfig = computed(() => data.bundle?.items.find(i => i.code === pillCode.value))
const maxPills = computed(() => selectedPill.value?.maxPills ?? 0)
const rate = computed(() => selectedPill.value?.rates[pillCount.value] ?? preview.value?.baseRate ?? 0)
const resources = computed(() => {
  const p = store.player, gate = preview.value
  if (!p || !gate) return []
  const region = data.bundle?.regions.find(r => r.code === p.idleRegionCode)
  const pending = pendingIdleRewards(p, props.now, region)
  return [
    { name: '修为', booked: p.exp, pending: pending.exp, required: gate.expRequired },
    { name: '灵石', booked: p.spiritStones, pending: pending.spiritStones, required: gate.breakthroughStones },
  ].map(resource => ({ ...resource, missing: Math.max(0, resource.required - resource.booked - resource.pending) }))
})
const locked = computed(() => props.disabled || !!store.player?.activeTribulation)
const canAct = computed(() => !!preview.value?.nextRealm && fresh.value && !needsRefresh.value && !busy.value
  && !locked.value && !preview.value.actionLocked && !outcome.value?.success && resources.value.length === 2)
const canSettle = computed(() => canAct.value && !preview.value?.ready
  && resources.value.some(r => r.booked < r.required) && resources.value.every(r => r.missing === 0))
const canConfirm = computed(() => canAct.value && preview.value?.ready === true && resources.value.every(r => r.booked >= r.required))
const ascending = ref(false)
let ascendTimer: ReturnType<typeof setTimeout> | undefined
let flashTimer: ReturnType<typeof setTimeout> | undefined
function setPills(event: Event) {
  const input = event.target as HTMLInputElement
  const value = Number(input.value)
  pillCount.value = Math.min(maxPills.value, Math.max(0, Number.isFinite(value) ? Math.floor(value) : 0))
  input.value = String(pillCount.value)
}
let initialSelection = true
async function loadPreview() {
  needsRefresh.value = true
  if (!await load() || !preview.value) return
  if (initialSelection) {
    const options = preview.value.pillOptions
    pillCode.value = (options.find(p => p.maxPills > 0) ?? options.find(p => p.available))?.code ?? 'elixir_breakthrough'
    pillCount.value = maxPills.value
    initialSelection = false
  }
  pillCount.value = Math.min(pillCount.value, maxPills.value)
  needsRefresh.value = false
}
async function refreshPreview() {
  await run(async () => { needsRefresh.value = true; await store.refresh(); await loadPreview() })
}
async function show() {
  clear(); initialSelection = true
  open.value = true; outcome.value = null; pillCount.value = 0; pillCode.value = 'elixir_breakthrough'; useWard.value = false; wardCode.value = ''
  await refreshPreview()
}
watch([playerState, locked], () => {
  if (open.value && !busy.value && !locked.value && !needsRefresh.value && !outcome.value?.success) void run(loadPreview)
})
// A lost response may still have committed. Reconcile by reading once, keep the
// original error visible, and require a fresh preview before another write.
async function reconcileWriteError(reason: unknown): Promise<never> {
  await store.refresh().catch(() => {})
  throw reason
}
async function settleAndRefresh() {
  if (!canSettle.value) return
  await run(async () => {
    needsRefresh.value = true; settling.value = true
    try {
      const result = await api<IdleResult>('/idle/settle', {}).catch(reconcileWriteError)
      journal.log(idleSettlementMessage(result.rewards))
      await store.refresh()
      await loadPreview()
    } finally { settling.value = false }
  })
}
async function submit() {
  if (!canConfirm.value || !Number.isInteger(pillCount.value) || pillCount.value < 0 || pillCount.value > maxPills.value) return
  await run(async () => {
    needsRefresh.value = true
    if (preview.value?.requiresTribulation) {
      const result = await api<TribulationResult>('/v1/player/tribulation/start', {
        pillCount: pillCount.value, pillCode: pillCode.value,
        ...(useWard.value && ward.value?.item ? { wardPillItemId: ward.value.item.id } : {}),
      }).catch(reconcileWriteError)
      if (result.message) journal.log(result.message)
      await store.refresh()
      if (result.active) open.value = false
      else { useWard.value = false; error.value = result.message ?? '叩关未成'; pillCount.value = 0; await loadPreview() }
      return
    }
    const result = await api<BreakthroughResult>('/v1/player/breakthrough', {
      pillCount: pillCount.value, pillCode: pillCode.value,
    }).catch(reconcileWriteError)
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
.breakthrough-resources { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-block: 8px; }
.breakthrough-resources > div { padding: 6px 8px; border: 1px solid #a0875370; }
.breakthrough-resources p { margin: 0; }
.pill-picker { display: grid; grid-template-columns: 44px max-content minmax(0, 1fr) 66px; gap: 8px; padding-block: 8px; }
.pill-picker > img { width: 44px; height: 44px; }
.pill-picker .pill-select { position:relative; min-width:0; display:flex; align-items:center; white-space:nowrap; }
.pill-select::after {
  content: ''; position: absolute; top: 50%; right: 10px; transform: translateY(-50%);
  border-inline: 5px solid transparent; border-top: 6px solid currentColor; pointer-events: none;
}
.pill-picker select {
  appearance: none; width: 100%; min-width: 0; padding: 6px 28px 6px 8px; white-space: nowrap;
  color: var(--text-primary); background: #0a1015; border: 1px solid #9c8659; font-size: 12px; letter-spacing: 0;
}
.pill-picker input { width: 100%; margin-top: 0; min-height: 38px; }
@media (forced-colors: active) {
  .pill-picker select { appearance: auto; padding-right: 4px; }
  .pill-select::after { display: none; }
}
@media (max-width: 700px) {
  .pill-picker { grid-template-columns: 38px minmax(0, 1fr) 64px; }
  .pill-picker > img { width: 38px; height: 38px; }
  .pill-picker .pill-select { grid-column: 1 / 3; }
  .pill-picker label { grid-column: 2 / -1; }
  .pill-picker input { grid-column: 3; }
}
.modal-wrap .breakthrough-rate { margin-top: 8px; line-height: 1.5; }
.table-scroll { margin-block: 8px; }
.stat-table caption { padding-bottom: 5px; }
.stat-table th, .stat-table td { padding-block: 5px; }
.dialog-actions { margin-top: 12px; }
.pill-picker > span, .breakthrough-rate > span, .detail-muted { color:var(--gold-bright); }
@media (min-width: 701px) {
  .modal-wrap .detail-muted, .modal-wrap .error-text { line-height: 1.5; }
  .modal-wrap .error-text { margin-top: 6px; }
  .pill-picker + .detail-muted { margin-top: 4px; }
  :global(.modal-wrap:has(.breakthrough-path) .modal-heading) { padding-bottom: 8px; margin-bottom: 10px; }
}
.ward-option { display:flex; align-items:center; gap:8px; min-height:44px; color:var(--text-primary); font-size:12px; line-height:1.7; letter-spacing:0; }
.ward-option input[type="checkbox"] { width:18px; height:18px; flex:none; padding:0; margin:0; box-shadow:none; accent-color:#295942; }
.ascend-film { position: fixed; inset: 0; width: 100%; height: 100%; object-fit: cover; z-index: 150; pointer-events: none; mix-blend-mode: screen; animation: ascend 3s ease-out both; }
@keyframes ascend { 0%,100% { opacity: 0; } 18%,68% { opacity: .85; } }
.rate-scale { display:flex; justify-content:space-between; flex-wrap:wrap; color:var(--gold-bright); margin:8px 0; font-size:13px }
.rate-track { margin-top:6px; display:flex; position:relative; width:100%; height:7px; background:#05090b; box-shadow:0 0 0 1px var(--gold-line) }
.rate-track i { background:var(--bar-exp) }
.rate-track i+i { background:#f5dfaa }
.rate-track b { position:absolute; top:-3px; height:13px; border-left:1px solid var(--gold-bright) }
.ward-row { display:flex; align-items:center; gap:12px; flex-wrap:wrap }
.ward-row select { flex:auto; padding:6px; font-size:13px }
</style>

<template>
  <PixelButton tone="gold" class="breakthrough-trigger" :class="{ 'breakthrough-ready': ready && !locked && (!open || canConfirm) }" :disabled="locked || busy || highest" @click="show">{{ highest ? '已达最高境界' : '突破境界' }}</PixelButton>
  <Teleport to="body">
    <video v-if="ascending && sceneVideoEnabled" class="ascend-film" aria-hidden="true" autoplay muted playsinline @error="ascending = false">
      <source :src="assetUrl('video/破境飞升特效.webm')" type="video/webm" />
      <source :src="assetUrl('video/破境飞升特效.mp4')" type="video/mp4" />
    </video><div v-if="flash" class="breakthrough-flash" aria-hidden="true"><i></i><b>破 境</b></div></Teleport>
  <PixelModal v-if="open" title="叩问仙途 · 境界突破" scene="天劫雷台" :dismissible="!busy" @close="open = false">
    <div v-if="outcome" class="breakthrough-outcome" :class="{ 'outcome-success': outcome.success }" role="status">
      <h3>{{ outcome.success ? '破境功成' : '且养道心' }}</h3><p>{{ outcome.message }}</p>
      <p v-if="outcome.success">消耗修为 {{ outcome.expSpent }} · 消耗破境丹 {{ outcome.pillsUsed }} 颗</p>
      <p v-if="outcome.unlockedRegions.length" class="unlocked-regions">山海新启 · {{ outcome.unlockedRegions.map(r => r.name).join('、') }}已解锁</p>
    </div>
    <template v-if="preview && !outcome?.success">
      <div class="breakthrough-path"><span>{{ preview.currentRealm.name }}</span><b>→</b><strong>{{ preview.nextRealm?.name ?? '已至此世巅峰' }}</strong></div>
      <template v-if="preview.nextRealm">
        <div class="breakthrough-resources">
          <div v-for="resource in resources" :key="resource.name">
            <p><strong>{{ resource.name }}</strong> · 门槛 {{ resource.required }}</p>
            <p>已入账 {{ resource.booked }} · 待领 {{ resource.pending }}</p>
            <p>预计收功后尚缺 <b>{{ resource.missing }}</b></p>
          </div>
        </div>
        <p class="detail-muted">基础成功率 {{ percent(preview.baseRate) }} · 失败损失修为 {{ preview.failureExpLoss }}</p>
        <div class="rate-scale">
          <span>本次 {{ percent(rate) }}</span><span>上限 {{ percent(preview.rateCap) }}</span>
          <div class="rate-track" role="meter" aria-label="突破成功率" :aria-valuemax="preview.rateCap * 100" :aria-valuenow="rate * 100">
            <i :style="{ width: percent(preview.baseRate / preview.rateCap) }"></i>
            <i :style="{ width: percent((rate - preview.baseRate) / preview.rateCap) }"></i>
            <b v-for="(step, dose) in selectedPill?.rates" :key="dose" :title="dose + ' 颗 · ' + percent(step)"
              :style="{ left: percent(step / preview.rateCap) }"></b>
          </div>
        </div>
        <div class="pill-picker">
          <img v-if="!needsRefresh" :src="assetUrl('icons/' + (pillConfig?.icon ?? '破境丹.png'))" alt="" />
          <span v-else aria-hidden="true"></span>
          <label :for="pillPickerId">破境丹药</label>
          <span class="pill-select">
            <select :id="pillPickerId" v-model="pillCode" aria-label="选择破境丹药" :disabled="busy || !fresh || needsRefresh" @change="pillCount = maxPills">
              <option v-for="pill in preview.pillOptions" :key="pill.code" :value="pill.code" :disabled="pill.effectivePills === 0">{{ pill.name }}（{{ pill.effectivePills && pill.owned ? '持有 ' + pill.owned : pillStatus[pill.unavailableReason!] }}）</option>
            </select>
          </span>
          <input type="number" aria-label="破境丹药数量" min="0" :max="maxPills" step="1" :value="pillCount" :disabled="busy || !fresh || needsRefresh || !maxPills" @input="setPills" />
        </div>
        <PillEffectDetails v-if="selectedPill" :pill="selectedPill" />
        <template v-if="preview.requiresTribulation">
          <p v-if="!selectedPill?.shieldMaxHpRatio" class="detail-muted">叩关成功率不代表渡劫存活率。</p>
          <p class="error-text">{{ preview.currentRealm.order === 4 ? '叩关成功后进入天劫，重伤会损伤道基。' : '叩关成功后立即进入天劫！无替劫灵偶时，致命雷击将永久删号。可主动散功保命。' }}</p>
          <div class="ward-row">
            <label v-if="ward" class="ward-option">
            <input v-model="useWard" type="checkbox" :disabled="!ward.item || busy" />
            <span>服用{{ ward.config.name }}（持有 {{ ward.item?.quantity ?? 0 }}）· 全场雷伤 −{{ percent(ward.config.useEffect?.value ?? 0) }}</span>
          </label>
          <select v-if="wards.length > 1" aria-label="选择避雷丹" :value="ward?.config.code" :disabled="busy"
            @change="wardCode = ($event.target as HTMLSelectElement).value">
            <option v-for="w in wards" :key="w.config.code" :value="w.config.code" :disabled="!w.item">{{ w.config.name }} ×{{ w.item?.quantity ?? 0 }}</option>
          </select>
          </div>
        </template>
        <p class="breakthrough-rate">{{ preview.requiresTribulation ? '本次叩关成功率' : '本次突破成功率' }} <strong>{{ percent(rate) }}</strong><span>确认后消耗 {{ pillCount }} 颗破境丹 · 本次可选 0～{{ maxPills }} 颗</span></p>
        <div v-if="preview.stats && store.player" class="table-scroll"><table class="stat-table"><caption>突破后的属性预览（含装备与主修）</caption><thead><tr><th>属性</th><th>当前</th><th>突破后</th><th>变化</th></tr></thead><tbody><tr v-for="stat in statLabels" :key="stat.key"><th>{{ stat.label }}</th><td>{{ store.player[stat.key] }}</td><td>{{ preview.stats[stat.key] }}</td><td :class="{ 'stat-gain': preview.stats[stat.key] > store.player[stat.key], 'stat-loss': preview.stats[stat.key] < store.player[stat.key] }">{{ signed(preview.stats[stat.key] - store.player[stat.key]) }}</td></tr></tbody></table></div>
        <p v-if="locked || preview.actionLocked" class="detail-muted">请先结束当前战斗或天劫，再刷新预览。</p>
        <p v-else-if="canSettle" class="detail-muted">预计收功后足额，可先结算，再确认突破。</p>
        <div class="dialog-actions">
          <PixelButton v-if="canSettle || settling" tone="gold" :disabled="!canSettle" @click="settleAndRefresh">{{ settling ? '正在收功…' : '收功并刷新预览' }}</PixelButton>
          <PixelButton tone="cinnabar" :disabled="!canConfirm" @click="submit">{{ outcome ? '再次叩关' : preview.requiresTribulation ? '叩关渡劫' : '运转突破' }}</PixelButton>
          <PixelButton :disabled="busy" @click="open = false">且再修行</PixelButton>
        </div>
      </template>
      <p v-else>当前已达最高境界，静候新的仙途。</p>
    </template>
    <p v-else-if="!outcome" class="detail-muted">{{ busy ? '推演破境机缘…' : '暂未取得突破预览。' }}</p>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
    <div v-if="!busy && !outcome?.success && (needsRefresh || !fresh || preview?.actionLocked)" class="dialog-actions"><PixelButton :disabled="locked" @click="refreshPreview">刷新角色与突破预览</PixelButton></div>
    <div v-if="outcome?.success" class="dialog-actions"><PixelButton tone="gold" @click="open = false">再赴山海</PixelButton></div>
  </PixelModal>
</template>
