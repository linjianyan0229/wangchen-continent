<script setup lang="ts">
import { assetUrl, actorMeditatePath, actorPortraitPath } from '../utils/assets'
import { computed, defineAsyncComponent, ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ApiError } from '../api'
import { useAuthStore, useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import type { PendingEvent, Region } from '../types'
import PixelPanel from '../components/pixel/PixelPanel.vue'
import PixelButton from '../components/pixel/PixelButton.vue'
import PixelModal from '../components/pixel/PixelModal.vue'
import MarketPanel from '../components/MarketPanel.vue'
import SectPanel from '../components/SectPanel.vue'
import InventoryPanel from '../components/InventoryPanel.vue'
import SkillsPanel from '../components/SkillsPanel.vue'
import BreakthroughControl from '../components/BreakthroughControl.vue'
import { useActiveBattle } from '../composables/useActiveBattle'
import { gameSocket, isAuthError } from '../services/gameSocket'
import { hasPlayerDied, holdBattleForDeath, playerDeath } from '../services/playerDeath'
import { nextStaminaSeconds, recoveredStamina, staminaRecoveryText } from '../utils/stamina'
import { preloadAsset } from '../utils/assetFallback'
import { idleCover, idleSettlementMessage, pendingIdleRewards } from '../utils/idleRewards'
import type { IdleResult } from '../api/contracts'
import SecretRealmPanel from '../components/SecretRealmPanel.vue'
const SoloDungeonPanel = defineAsyncComponent(() => import('../components/SoloDungeonPanel.vue'))
const ForgeChamberModal = defineAsyncComponent(() => import('../components/ForgeChamberModal.vue'))
const AlchemyFurnace = defineAsyncComponent(() => import('../components/AlchemyFurnace.vue'))
const route = useRoute(), router = useRouter(), data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { inActiveBattle, reopenBattle } = useActiveBattle()
const now = ref(Date.now()), busy = ref(false), error = ref(''), chooseRegion = ref(false), pending = ref<PendingEvent | null>(null), regions = ref<Region[]>([]), logElement = ref<HTMLElement>()
const page = computed(() => route.path.slice(1)), player = computed(() => store.player!)
const soloTrial = computed(() => route.query.trial === 'solo')
const actionLocked = computed(() => busy.value || inActiveBattle.value || !!store.player?.activeTribulation)
const exploreRegionCode = computed(() => journal.exploreRegionCode)
const journalOpen = ref(false)
const rewardNotice = ref(''), rewardKey = ref(0)
const furnaceOpen = ref(false), forgeId = ref<number>()
watch(page, () => { furnaceOpen.value = false; forgeId.value = undefined })
const meditateMissing = ref(false)
const actorSource = computed(() => page.value === 'idle' && !meditateMissing.value ? actorMeditatePath(player.value.avatarCode) : actorPortraitPath(player.value.avatarCode))
function actorError() { if (page.value === 'idle') meditateMissing.value = true }
watch(() => player.value.avatarCode, () => { meditateMissing.value = false })
let rewardTimer: ReturnType<typeof setTimeout> | undefined
let disposed = false
let errorEpoch = 0
let regionsRequestSerial = 0
let regionsRefreshPending = false
function celebrate(message: string) {
  if (!message) return
  clearTimeout(rewardTimer)
  rewardNotice.value = message; rewardKey.value++
  rewardTimer = setTimeout(() => { rewardNotice.value = '' }, 2300)
}
const currentRegion = computed(() => data.bundle?.regions.find(r => r.code === (page.value === 'explore' ? exploreRegionCode.value || player.value.idleRegionCode : player.value.idleRegionCode)))
const maxOfflineSeconds = computed(() => player.value.maxOfflineSeconds ?? 43200)
const pendingIdle = computed(() => pendingIdleRewards(player.value, now.value, currentRegion.value))
const elapsed = computed(() => pendingIdle.value.seconds)
const idleExpRate = computed(() => player.value.idleExpPerSec ?? currentRegion.value?.idleExpPerSec ?? 0)
const idleStonesRate = computed(() => player.value.idleStonesPerSec ?? currentRegion.value?.idleStonesPerSec ?? 0)
const incenseUntil = computed(() => Date.parse(player.value.expBuffUntil ?? '') || 0)
const activeIncense = computed(() => incenseUntil.value > now.value)
const incenseName = computed(() => data.bundle?.items.find(i => i.useEffect?.type === 'EXP_BUFF'
  && i.useEffect.ratio === player.value.expBuffRatio)?.name ?? '悟道香')
const idleExp = computed(() => pendingIdle.value.exp)
const idleStones = computed(() => pendingIdle.value.spiritStones)
const effectiveIdleExpRate = computed(() => idleExpRate.value * (activeIncense.value ? 1 + (player.value.expBuffRatio ?? 0) : 1))
const duration = computed(() => `${Math.floor(elapsed.value / 3600)}时 ${Math.floor(elapsed.value % 3600 / 60)}分 ${elapsed.value % 60}秒`)
const stamina = computed(() => recoveredStamina(player.value, now.value))
const recovery = computed(() => stamina.value >= player.value.maxStamina ? '精力充盈' : `${nextStaminaSeconds(player.value, now.value)} 秒后恢复 1 点`)
interface ExploreResult { type: string; event?: PendingEvent; pendingEvent?: PendingEvent | null; choice?: { code: string; outcomeText?: string }; outcomeText?: string; rewards?: { exp: number; spiritStones: number; items: { itemCode: string; quantity: number }[] }; regions?: Region[]; currentRegionCode?: string; battleId?: string; battleState?: unknown }
async function handle(task: () => Promise<void>) {
  if (disposed || busy.value || hasPlayerDied()) return
  const epoch = errorEpoch
  busy.value = true; error.value = ''
  try { await task() } catch (e) {
    if (disposed) return
    if (hasPlayerDied()) return
    if (e instanceof ApiError && (isAuthError(e.status) || isAuthError(e.code)) && holdBattleForDeath()) { gameSocket.revoke(); return }
    if (e instanceof ApiError && (isAuthError(e.status) || isAuthError(e.code))) { useAuthStore().clear(); store.player = null; await router.push('/login').catch(() => {}); return }
    if (epoch === errorEpoch) error.value = e instanceof Error ? e.message : '此番行事未成，请稍后再试。'
  } finally { busy.value = false; flushRegionsRefresh() }
}
async function loadRegions() {
  if (hasPlayerDied()) return
  const serial = ++regionsRequestSerial
  try {
    const result = await api<ExploreResult>('/explore/regions')
    if (disposed || hasPlayerDied() || serial !== regionsRequestSerial) return
    regions.value = result.regions?.filter(region => region.type === 'OPEN_WORLD') ?? []
    pending.value = result.pendingEvent ?? null
    journal.exploreRegionCode = result.currentRegionCode ?? store.player?.idleRegionCode ?? ''
  } catch (cause) {
    if (!disposed && serial === regionsRequestSerial) throw cause
  }
}
function flushRegionsRefresh() {
  if (disposed || hasPlayerDied() || busy.value || !regionsRefreshPending) return
  regionsRefreshPending = false
  void handle(loadRegions).catch(() => {})
}
function requestRegionsRefresh() {
  if (hasPlayerDied()) return
  // Invalidate an older GET, then refresh after any gameplay action has settled.
  regionsRequestSerial++
  regionsRefreshPending = true
  flushRegionsRefresh()
}
function realmName(order: number) { return data.bundle?.realms.find(r => r.order === order)?.name ?? '更高境界' }
function npcPortraitSource(path: string) { return assetUrl(path) }
function rewardText(result: ExploreResult) {
  const r = result.rewards
  if (!r) return ''
  return [r.exp ? `修为 +${r.exp}` : '', r.spiritStones ? `灵石 +${r.spiritStones}` : '', ...r.items.map(i => `${data.bundle?.items.find(v => v.code === i.itemCode)?.name ?? '无名物品'} ×${i.quantity}`)].filter(Boolean).join(' · ')
}
async function settle() { await handle(async () => {
  const result = await api<IdleResult>('/idle/settle', {})
  journal.log(idleSettlementMessage(result.rewards))
  await store.refresh()
  celebrate('修为 +' + result.rewards.exp + ' · 灵石 +' + result.rewards.spiritStones)
}) }
async function switchRegion(region: Region) {
  if (inActiveBattle.value) { reopenBattle(); return }
  if (!region.unlocked || region.code === currentRegion.value?.code || actionLocked.value) return
  await handle(async () => {
    if (page.value === 'explore') {
      await api('/explore/region', { regionCode: region.code }); await loadRegions()
      journal.log('前往' + region.name + '历练。'); return
    }
    void preloadAsset(assetUrl(idleCover(region)))
    const result = await api<{ rewards: { exp: number; spiritStones: number } }>('/idle/switch-region', { regionCode: region.code })
    await store.refresh(); chooseRegion.value = false; await loadRegions()
    journal.log(`移步${region.name}。先前修行已结算：修为 +${result.rewards.exp}，灵石 +${result.rewards.spiritStones}。`)
  })
}
async function explore() {
  if (inActiveBattle.value) { reopenBattle(); return }
  await handle(async () => {
    const result = await api<ExploreResult>('/explore/step', { regionCode: exploreRegionCode.value || player.value.idleRegionCode })
    if (result.event) journal.log(result.event.text + (result.rewards ? `　${rewardText(result)}` : ''))
    if (result.rewards) celebrate(rewardText(result))
    pending.value = result.pendingEvent ?? (result.type === 'CHOICE' ? result.event ?? null : null)
    if (result.type === 'COMBAT' && result.battleId) window.dispatchEvent(new CustomEvent('wangchen-battle', { detail: result.battleState }))
    await store.refresh()
  })
}
async function choice(code: string) { await handle(async () => {
  if (!pending.value) return
  const selected = pending.value.choices.find(option => option.code === code)
  const result = await api<ExploreResult>('/explore/choice', { eventCode: pending.value.eventCode ?? pending.value.code, choiceCode: code })
  const outcome = result.outcomeText ?? result.choice?.outcomeText ?? selected?.outcomeText
  pending.value = null; await store.refresh()
  journal.log([outcome ? `结局：${outcome}` : '机缘已定。', rewardText(result)].filter(Boolean).join(' '))
  celebrate([outcome, rewardText(result)].filter(Boolean).join(' · '))
}) }
watch(() => store.player?.realmOrder, (order, previous) => {
  if (order && previous && order !== previous) requestRegionsRefresh()
})
watch(inActiveBattle, (active, previous) => {
  if (hasPlayerDied() || active || !previous) return
  errorEpoch++; error.value = ''
  // Also runs while bag/skills/idle is shown, so returning to exploration is fresh.
  requestRegionsRefresh()
}, { flush: 'sync' })
watch(playerDeath, state => { if (state) { errorEpoch++; regionsRequestSerial++; regionsRefreshPending = false; pending.value = null; chooseRegion.value = false; error.value = ''; clearTimeout(rewardTimer) } }, { flush: 'sync' })
watch(() => journal.regionRevision, () => { if (page.value === 'explore') requestRegionsRefresh() })
watch(() => route.path, () => { errorEpoch++; error.value = ''; if (['idle', 'explore', 'secret'].includes(page.value)) requestRegionsRefresh() }, { immediate: true })
watch([journalOpen, () => journal.logs.at(-1)?.id], async () => { await nextTick(); if (logElement.value) logElement.value.scrollTop = logElement.value.scrollHeight })
let timer: ReturnType<typeof setInterval>
onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, 1000); if (!journal.logs.length) journal.log('初入望尘，山海苍茫。你的仙途自此启程。') })
onBeforeUnmount(() => { disposed = true; regionsRequestSerial++; clearInterval(timer); clearTimeout(rewardTimer) })
</script>
<template><div class="journey-content">
  <p v-if="error" class="error-banner" role="alert">{{ error }}<button aria-label="关闭提示" @click="error = ''">✕</button></p>
  <template v-if="page === 'idle' || page === 'explore'">
    <div v-if="page === 'explore'" class="region-strip">
      <button v-for="region in regions" :key="region.code" :disabled="!region.unlocked || actionLocked"
        :class="{ selected: region.code === currentRegion?.code }" :title="region.reason ?? region.description"
        @click="region.code !== currentRegion?.code && switchRegion(region)">
        <strong>{{ region.name }}</strong>
        <small>{{ region.code === currentRegion?.code ? '当前所在' : region.unlocked ? '移步此地' : `需${realmName(region.requiredRealmOrder)}` }}</small>
      </button>
    </div>
    <div class="mountain-actor" :class="{ meditating: page === 'idle' }">
      <img :src="actorSource" :alt="player.daoName" @error="actorError" />
      <div v-if="page === 'idle'" class="qi-particles"><i v-for="n in 6" :key="n"></i></div>
    </div>
    <div v-if="rewardNotice" :key="rewardKey" class="reward-float" role="status">{{ rewardNotice }}</div>
    <div class="journey-log">
      <button class="log-trigger" :aria-expanded="journalOpen" @click="journalOpen = !journalOpen">修行手札 <span>{{ journal.logs.at(-1)?.text }}</span>{{ journalOpen ? '⌄' : '⌃' }}</button>
      <div v-show="journalOpen" ref="logElement" class="journal-entries" aria-live="polite">
        <p v-for="log in journal.logs" :key="log.id"><time>{{ log.time }}</time>{{ log.text }}</p>
      </div>
    </div>
    <PixelPanel class="journey-float">
      <h2>{{ page === 'idle' && currentRegion?.code === 'wild_bluestone' ? '灵泉洞府' : currentRegion?.name }} <small>{{ page === 'idle' ? duration : recovery }}</small></h2>
      <template v-if="page === 'idle'">
        <p v-if="activeIncense">{{ incenseName }} · 修为 +{{ Math.round((player.expBuffRatio ?? 0) * 100) }}% · 剩余 {{ Math.ceil((incenseUntil - now)/60000) }} 分钟</p>
        <div class="idle-summary"><span>待领修为 <b>+{{ idleExp }}</b></span><span>待领灵石 <b>+{{ idleStones }}</b></span></div>
        <p class="idle-rate"><template v-if="currentRegion?.code === 'wild_bluestone'">青石荒野 · </template>每分钟 {{ (effectiveIdleExpRate*60).toFixed(1) }} 修为 / {{ (idleStonesRate*60).toFixed(1) }} 灵石</p>
      </template>
      <p v-else>{{ currentRegion?.description }}</p>
      <div class="main-actions"><template v-if="page === 'idle'">
        <PixelButton tone="gold" :disabled="actionLocked || elapsed < 1" @click="settle">{{ busy ? '灵息流转…' : '收功结算' }}</PixelButton>
        <BreakthroughControl :disabled="actionLocked" :now="now" />
        <PixelButton class="furnace-entry" :disabled="actionLocked" @click="furnaceOpen = true"><img :src="assetUrl('icons/hud-alchemy.svg')" alt="" />炼丹炉</PixelButton>
        <PixelButton class="furnace-entry" :disabled="actionLocked" @click="forgeId = 0"><img :src="assetUrl('icons/hud-forge.svg')" alt="" />洞府器房</PixelButton>
        <button class="text-button" :disabled="actionLocked" @click="chooseRegion = true">切换挂机地</button>
        <button class="text-button" @click="router.push('/explore')">外出历练 →</button>
      </template><template v-else>
        <PixelButton v-if="inActiveBattle" tone="gold" @click="reopenBattle">返回当前战局</PixelButton>
        <PixelButton v-else tone="gold" :disabled="actionLocked || stamina < (currentRegion?.exploreStaminaCost ?? 1)" @click="explore">{{ busy ? '探寻机缘…' : `点击探索 · ${currentRegion?.exploreStaminaCost ?? 1} 精力` }}</PixelButton>
        <PixelButton tone="gold" @click="router.push('/tower')">
          <img :src="assetUrl('icons/hud-tower.svg')" width="20" height="20" alt="" />锁妖塔 · 试锋
        </PixelButton>
        <PixelButton @click="router.push('/idle')">返回洞府</PixelButton>
        <small>{{ staminaRecoveryText(player) }}</small>
      </template></div>
      <p v-if="elapsed >= maxOfflineSeconds && page === 'idle'" class="ink-notice">灵气已满，请及时收功。</p></PixelPanel>
  </template>
  <InventoryPanel v-else-if="page === 'bag'" @forge="forgeId = $event" />
  <SkillsPanel v-else-if="page === 'skills'" />
  <MarketPanel v-else-if="page === 'market'" />
  <SectPanel v-else-if="page === 'sect'" />
  <div v-else-if="page === 'secret'" class="trial-page">
    <nav class="trial-tabs" aria-label="试炼类型">
      <button :aria-pressed="!soloTrial" @click="router.push('/secret')">组队秘境</button>
      <button :aria-pressed="soloTrial" @click="router.push('/secret?trial=solo')">单人秘境</button>
    </nav>
    <SoloDungeonPanel v-if="soloTrial" />
    <SecretRealmPanel v-else />
  </div>
  <ForgeChamberModal v-if="forgeId !== undefined" :item-id="forgeId" @close="forgeId = undefined" />
  <AlchemyFurnace v-if="furnaceOpen" @close="furnaceOpen = false" />
  <PixelModal v-if="chooseRegion" title="寻一处灵地" :dismissible="!busy" @close="chooseRegion = false">
    <p>移步前自动结算修行所得。下方为每分钟基础产出。</p>
    <div class="region-choices">
      <button v-for="region in regions" :key="region.code" type="button"
        :aria-pressed="region.code === player.idleRegionCode" :class="{ locked: !region.unlocked }"
        :disabled="!region.unlocked || actionLocked || region.code === player.idleRegionCode"
        :title="region.reason || region.description" @click="switchRegion(region)">
        <img :src="assetUrl(idleCover(region))" alt="" loading="lazy" />
        <span v-if="region.code === player.idleRegionCode" class="region-state">正在此地修行</span>
        <span v-else-if="!region.unlocked" class="region-state">第 {{ region.requiredRealmOrder }} 阶解锁</span>
        <strong>{{ region.name }}</strong>
        <span class="region-yield">修为 {{ +(region.idleExpPerSec * 60).toFixed(2) }} · 灵石 {{ +(region.idleStonesPerSec * 60).toFixed(2) }}</span>
      </button>
    </div>
    <p v-if="error" class="error-text" role="alert">{{ error }}</p>
  </PixelModal>
  <PixelModal v-if="pending" :title="pending.name ?? '山野奇遇'"><div class="encounter-layout" :class="{ 'has-npc': pending.npcPortrait }">
    <aside v-if="pending.npcPortrait" class="encounter-npc"><img :src="npcPortraitSource(pending.npcPortrait)" :alt="pending.npcName ?? '奇遇人物'" /><strong>{{ pending.npcName }}</strong><span>{{ pending.npcTitle }}</span><small v-if="pending.storyLine">山海奇缘<span v-if="pending.storyChapter"> · 第 {{ pending.storyChapter }} 章</span></small></aside>
    <section class="encounter-story"><div v-if="!pending.npcPortrait" class="encounter-mark">缘</div><p class="encounter-text">{{ pending.text }}</p><div class="choice-options"><PixelButton v-for="option in pending.choices" :key="option.code" class="encounter-choice" :disabled="actionLocked || (option.costStones ?? 0) > (store.player?.spiritStones ?? 0)" @click="choice(option.code)"><span>{{ option.text }}</span><small v-if="(option.costStones ?? 0) > 0" class="choice-cost">消耗 {{ option.costStones }} 灵石</small><small v-if="(option.costStones ?? 0) > (store.player?.spiritStones ?? 0)" class="choice-insufficient">灵石不足</small></PixelButton></div><p v-if="error" class="error-text" role="alert">{{ error }}</p><small>此番奇遇已记入行囊，重返山海仍可续缘。</small></section>
  </div></PixelModal>
</div></template>
<style scoped>
.encounter-layout { display:grid; grid-template-columns:minmax(0,1fr); gap:16px; align-items:start; }
.encounter-layout.has-npc { grid-template-columns:minmax(112px,136px) minmax(0,1fr); gap:16px; }
.encounter-npc { display:flex; flex-direction:column; align-items:center; gap:5px; padding:8px 7px; border:1px solid var(--gold-line); background:var(--ink-glass-strong); color:#f0ddb2; text-align:center; box-shadow:none; }
.encounter-npc img { display:block; width:min(100%,128px); height:136px; object-fit:contain; image-rendering:auto; filter:drop-shadow(0 2px 1px #1b2118); }
.encounter-npc strong { font-size:12px; line-height:1.5; }
.encounter-npc > span { font-size:10px; line-height:1.5; color:#e2c98f; }
.encounter-npc small { display:block; margin:0; color:#fff0c4; font-size:9px; line-height:1.5; }
.encounter-story { min-width:0; }
.encounter-story > .encounter-text { color:var(--text-primary); line-height:2; }
.encounter-choice { width:100%; display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:3px 10px; }
.encounter-choice > span:first-child { min-width:0; flex:1; }
.encounter-choice .choice-cost,.encounter-choice .choice-insufficient { margin:0; font-size:10px; line-height:1.4; color:#f5dfa4; }
.encounter-choice .choice-insufficient { flex-basis:100%; color:#ffc2a8; }
@media (max-width:560px) {
  .encounter-layout.has-npc { grid-template-columns:minmax(0,1fr); gap:10px; }
  .encounter-npc { display:grid; grid-template-columns:82px minmax(0,1fr); justify-items:start; align-items:center; column-gap:10px; padding:6px 8px; text-align:left; }
  .encounter-npc img { grid-row:span 3; width:82px; height:92px; }
  .encounter-npc strong,.encounter-npc > span,.encounter-npc small { justify-self:start; }
  .encounter-npc strong { font-size:11px; }
  .encounter-npc > span { font-size:9px; }
  .encounter-story > .encounter-text { font-size:12px; line-height:1.8; }
  .encounter-choice { padding:8px 10px; }
}
@media(max-width:420px) { .main-actions > small { white-space: normal; line-height: 1.8; } }
</style>
