<script setup lang="ts">
import { computed, ref, watch, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, ApiError } from '../api'
import { useAuthStore, useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import type { PendingEvent, Region } from '../types'
import PixelPanel from '../components/pixel/PixelPanel.vue'
import PixelButton from '../components/pixel/PixelButton.vue'
import PixelModal from '../components/pixel/PixelModal.vue'
import PixelSceneMedia from '../components/pixel/PixelSceneMedia.vue'
import { sceneVideoEnabled } from '../composables/usePreferences'
import MarketPanel from '../components/MarketPanel.vue'
import SectPanel from '../components/SectPanel.vue'
import AlchemyFurnace from '../components/AlchemyFurnace.vue'
import InventoryPanel from '../components/InventoryPanel.vue'
import SkillsPanel from '../components/SkillsPanel.vue'
import BreakthroughControl from '../components/BreakthroughControl.vue'
import { useActiveBattle } from '../composables/useActiveBattle'
import { gameSocket, isAuthError } from '../services/gameSocket'
import { hasPlayerDied, holdBattleForDeath, playerDeath } from '../services/playerDeath'
import { nextStaminaSeconds, recoveredStamina, staminaRecoveryText } from '../utils/stamina'
import { battleAsset } from '../components/battle/battleSnapshot'
const route = useRoute(), router = useRouter(), data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { inActiveBattle, reopenBattle } = useActiveBattle()
const now = ref(Date.now()), busy = ref(false), error = ref(''), chooseRegion = ref(false), pending = ref<PendingEvent | null>(null), regions = ref<Region[]>([]), logElement = ref<HTMLElement>()
const page = computed(() => route.path.slice(1)), player = computed(() => store.player!)
const actionLocked = computed(() => busy.value || inActiveBattle.value || !!store.player?.activeTribulation)
const exploreRegionCode = ref('')
const rewardNotice = ref(''), rewardKey = ref(0)
const secretPreviews = computed(() => {
  const bundle = data.bundle
  if (!bundle) return []
  return bundle.regions.filter(region => region.type === 'SECRET_REALM').map(region => {
    const code = region.teamUnlockRule?.keyItemCode
    const key = bundle.items.find(item => item.code === code)
    const owned = player.value.items.reduce((sum, item) =>
      item.itemCode === code && item.status === 'BAG' ? sum + item.quantity : sum, 0)
    return { region, key, owned }
  })
})
const furnaceOpen = ref(false)
watch(page, () => { furnaceOpen.value = false })
const liveCave = computed(() => page.value === 'idle' && sceneVideoEnabled.value)
const meditateMissing = ref(false)
const sceneViewport = ref<HTMLElement>()
const sceneProjection = ref({ width: '100%', height: '100%', left: '0px', top: '0px' })
let sceneObserver: ResizeObserver | undefined
function projectScene() {
  const viewport = sceneViewport.value
  if (!viewport) return
  const cw = viewport.clientWidth, ch = viewport.clientHeight
  if (!cw || !ch) return
  const scale = Math.max(cw / 1280, ch / 720)
  const width = Math.ceil(1280 * scale), height = Math.ceil(720 * scale)
  const focalX = page.value === 'idle' && cw / ch < 1.15 ? (liveCave.value ? .46 : .60) : .50
  sceneProjection.value = { width: width + 'px', height: height + 'px',
    left: Math.round((cw - width) * focalX) + 'px', top: Math.round((ch - height) * .50) + 'px' }
}
watch([sceneViewport, page, liveCave], () => {
  sceneObserver?.disconnect()
  if (sceneViewport.value) {
    sceneObserver ??= new ResizeObserver(projectScene)
    sceneObserver.observe(sceneViewport.value)
    projectScene()
  }
}, { flush: 'post' })
const actorSource = computed(() => '/assets/actors/' + player.value.avatarCode + (page.value === 'idle' && !meditateMissing.value ? '_meditate' : '') + '.png')
function actorError() { if (page.value === 'idle') meditateMissing.value = true }
watch(() => player.value.avatarCode, () => { meditateMissing.value = false })
const sceneBackground = computed(() => battleAsset(page.value === 'idle' ? (liveCave.value ? 'scene-cave-idle-loop-poster.webp' : 'scene-cave-idle.webp') : currentRegion.value?.background, 'scenes', 'scene-explore-wild.webp'))
const secretBackground = computed(() => battleAsset(secretPreviews.value[0]?.region.background, 'scenes', 'scene-secret-sword-tomb.webp'))
function showSecretPreview() { if (!inActiveBattle.value) void router.push('/secret') }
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
const elapsed = computed(() => Math.max(0, Math.min(maxOfflineSeconds.value, Math.floor((now.value - Date.parse(player.value.idleSettledAt)) / 1000))))
const idleExpRate = computed(() => player.value.idleExpPerSec ?? currentRegion.value?.idleExpPerSec ?? 0)
const idleStonesRate = computed(() => player.value.idleStonesPerSec ?? currentRegion.value?.idleStonesPerSec ?? 0)
const idleExp = computed(() => Math.floor(elapsed.value * idleExpRate.value))
const idleStones = computed(() => Math.floor(elapsed.value * idleStonesRate.value))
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
    regions.value = result.regions ?? []; pending.value = result.pendingEvent ?? null
    exploreRegionCode.value = result.currentRegionCode ?? store.player?.idleRegionCode ?? ''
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
function npcPortraitSource(path: string) { return path.startsWith('/') ? path : '/assets/' + path.replace(/^assets\//, '') }
function rewardText(result: ExploreResult) {
  const r = result.rewards
  if (!r) return ''
  return [r.exp ? `修为 +${r.exp}` : '', r.spiritStones ? `灵石 +${r.spiritStones}` : '', ...r.items.map(i => `${data.bundle?.items.find(v => v.code === i.itemCode)?.name ?? '无名物品'} ×${i.quantity}`)].filter(Boolean).join(' · ')
}
async function settle() { await handle(async () => {
  const result = await api<{ rewards: { exp: number; spiritStones: number }; deltaSec: number }>('/idle/settle', {})
  await store.refresh(); journal.log(`收功归元。修为 +${result.rewards.exp}，灵石 +${result.rewards.spiritStones}。`)
  celebrate('修为 +' + result.rewards.exp + ' · 灵石 +' + result.rewards.spiritStones)
}) }
async function switchRegion(region: Region) {
  if (inActiveBattle.value) { reopenBattle(); return }
  await handle(async () => {
    if (page.value === 'explore') {
      await api('/explore/region', { regionCode: region.code }); await loadRegions()
      journal.log('前往' + region.name + '历练。'); return
    }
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
watch(() => journal.logs.length, async () => { await nextTick(); if (logElement.value) logElement.value.scrollTop = logElement.value.scrollHeight })
let timer: ReturnType<typeof setInterval>
onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, 1000); if (!journal.logs.length) journal.log('初入望尘，山海苍茫。你的仙途自此启程。') })
onBeforeUnmount(() => { disposed = true; sceneObserver?.disconnect(); regionsRequestSerial++; clearInterval(timer); clearTimeout(rewardTimer) })
</script>
<template><div class="journey-content">
  <div class="stage-title"><div><span class="eyebrow">望尘山海录</span><h1>{{ ({idle: '洞府修行', explore: '外出历练', bag: '储物袋', skills: '功法神通', secret: '诸天秘境', market: '山下坊市', sect: '仙门故里'} as Record<string,string>)[page] }}</h1></div><span class="chapter">同修之章 <i>◆</i> {{ store.realm?.name }}</span></div>
  <p v-if="error" class="error-banner" role="alert">{{ error }}<button aria-label="关闭提示" @click="error = ''">✕</button></p>
  <template v-if="page === 'idle' || page === 'explore'">
    <div v-if="page === 'explore'" class="region-strip"><button v-for="region in regions" :key="region.code" :disabled="(region.type === 'OPEN_WORLD' && !region.unlocked) || actionLocked" :class="{ selected: region.code === (exploreRegionCode || player.idleRegionCode) }" :title="region.reason ?? region.description" @click="region.type === 'SECRET_REALM' ? showSecretPreview() : region.code !== (exploreRegionCode || player.idleRegionCode) && switchRegion(region)"><strong><img v-if="region.type === 'SECRET_REALM'" class="region-type-mark" src="/assets/icons/icon_secret_key.png" alt="秘境" />{{ region.name }}</strong><small>{{ region.code === (exploreRegionCode || player.idleRegionCode) ? '当前所在' : region.type === 'SECRET_REALM' ? '查看预览 · 尚未开放' : region.unlocked ? '移步此地' : `需${realmName(region.requiredRealmOrder)}` }}</small></button></div>
    <PixelPanel class="scene-panel"><div ref="sceneViewport" class="scene" :class="{ 'scene-idle': page === 'idle' }"><div class="scene-stage-canvas" :class="{ 'live-cave': liveCave }" :style="sceneProjection">
      <PixelSceneMedia class="scene-bg-image" :poster="sceneBackground" :video-base="page === 'idle' ? '/assets/video/scene-cave-idle-loop' : undefined" /><div class="scene-vignette"></div><div v-if="page === 'idle'" class="actor-ground-shadow" aria-hidden="true"></div><img class="scene-actor" :class="{ 'actor-meditating': page === 'idle' && !meditateMissing }" :src="actorSource" :alt="player.daoName" @error="actorError" /><div v-if="page === 'idle' && !liveCave" class="qi-particles" aria-hidden="true"><i></i><i></i><i></i><i></i><i></i></div></div><div class="scene-label"><span>{{ page === 'idle' ? '灵泉洞府' : currentRegion?.name }}</span><small>{{ page === 'idle' ? '松风入定 · 静候灵息' : currentRegion?.description }}</small></div><div class="scene-badge">{{ page === 'idle' ? '闭关修行中' : `精力 ${stamina} / ${player.maxStamina}` }}<span class="status-dot"></span></div><div v-if="rewardNotice" :key="rewardKey" class="reward-float" role="status">{{ rewardNotice }}</div><button v-if="page === 'idle'" class="furnace-entry" :disabled="actionLocked" @click="furnaceOpen = true"><img src="/assets/icons/icon_alchemy_furnace.png" alt="" />炼丹炉</button>
      <button v-else class="furnace-entry codex-entry" :disabled="actionLocked" @click="journal.codexOpen = true">山海奇缘<span>已结缘 {{ journal.met }}</span></button>
      <div class="scene-caption"><span>{{ page === 'idle' ? '山中无甲子，寒尽不知年。' : '青石古道，云深处自有机缘。' }}</span><small>{{ page === 'idle' ? `每分钟 ${(idleExpRate * 60).toFixed(1)} 修为 · ${(idleStonesRate * 60).toFixed(1)} 灵石` : recovery }}</small></div></div></PixelPanel>
    <PixelPanel variant="scroll" class="journal-panel"><div class="journal-heading"><h2>历练日志</h2><small>山海有记 · 仙缘留痕</small></div><div ref="logElement" class="journal-entries" aria-live="polite"><p v-for="log in journal.logs" :key="log.id"><time>{{ log.time }}</time><span>{{ log.text }}</span></p></div><div v-if="page === 'idle'" class="idle-summary"><span>已修行 <b>{{ duration }}</b></span><span>待领修为 <b>{{ idleExp }}</b></span><span>待领灵石 <b>{{ idleStones }}</b></span></div><div class="main-actions"><template v-if="page === 'idle'"><PixelButton tone="gold" :disabled="actionLocked || elapsed < 1" @click="settle">{{ busy ? '灵息流转…' : '收功结算' }}</PixelButton><PixelButton :disabled="actionLocked" @click="chooseRegion = true">切换挂机地</PixelButton><BreakthroughControl :disabled="actionLocked" /><PixelButton @click="router.push('/explore')">外出历练 <span>→</span></PixelButton></template><template v-else><PixelButton v-if="inActiveBattle" tone="gold" @click="reopenBattle">返回当前战局</PixelButton><PixelButton v-else tone="gold" :disabled="actionLocked || stamina < (currentRegion?.exploreStaminaCost ?? 1)" @click="explore">{{ busy ? '探寻机缘…' : `点击探索 · ${currentRegion?.exploreStaminaCost ?? 1} 精力` }}</PixelButton><PixelButton @click="router.push('/idle')">返回洞府</PixelButton><small>{{ staminaRecoveryText(player) }}</small></template></div><p v-if="elapsed >= maxOfflineSeconds && page === 'idle'" class="ink-notice">灵气已满，请及时收功。</p></PixelPanel>
  </template>
  <InventoryPanel v-else-if="page === 'bag'" />
  <SkillsPanel v-else-if="page === 'skills'" />
  <MarketPanel v-else-if="page === 'market'" />
  <SectPanel v-else-if="page === 'sect'" />
  <PixelPanel v-else class="coming-panel secret-coming" :style="{ backgroundImage: 'linear-gradient(#0a201bd4, #10251feb), url(' + JSON.stringify(secretBackground) + ')' }">
    <img src="/assets/icons/icon_secret_key.png" alt="" />
    <span class="eyebrow">秘境篇 · v0.3</span>
    <h2>一人难破万古阵，邀君共叩太虚门。</h2>
    <p>太虚剑冢封印未解。炼气大圆满后可与道友合力破阵，组队玩法将在 v0.3 开放。</p>
    <div class="secret-grid">
      <article v-for="{ region, key, owned } in secretPreviews" :key="region.code" class="secret-preview">
        <strong>{{ region.name }}</strong>
        <span>入境需 {{ realmName(region.requiredRealmOrder) }} · 至少 {{ region.teamUnlockRule?.minTeamSize ?? 2 }} 位道友</span>
        <span>{{ region.description }}</span>
        <p v-if="key">
          <img :src="`/assets/icons/${key.icon}`" alt="" width="32" height="32" />
          <span>{{ key.name }} · 持有 {{ owned }}</span>
        </p>
        <small>v0.3 组队开放 · 暂不消耗钥匙</small>
      </article>
    </div>
    <PixelButton @click="router.push('/idle')">且回洞府，修养道心</PixelButton>
  </PixelPanel>
  <AlchemyFurnace v-if="furnaceOpen" @close="furnaceOpen = false" />
  <PixelModal v-if="chooseRegion" title="寻一处灵地" dismissible @close="!busy && (chooseRegion = false)"><p>移步前将自动结算当前修行所得。</p><div class="region-choices"><button v-for="region in regions.filter(r => r.type === 'OPEN_WORLD')" :key="region.code" :disabled="!region.unlocked || actionLocked || region.code === player.idleRegionCode" @click="switchRegion(region)"><strong>{{ region.name }}</strong><small>{{ region.code === player.idleRegionCode ? '正在此地修行' : region.unlocked ? '前往修行' : region.reason }}</small></button></div><p v-if="error" class="error-text" role="alert">{{ error }}</p></PixelModal>
  <PixelModal v-if="pending" :title="pending.name ?? '山野奇遇'"><div class="encounter-layout" :class="{ 'has-npc': pending.npcPortrait }">
    <aside v-if="pending.npcPortrait" class="encounter-npc"><img :src="npcPortraitSource(pending.npcPortrait)" :alt="pending.npcName ?? '奇遇人物'" /><strong>{{ pending.npcName }}</strong><span>{{ pending.npcTitle }}</span><small v-if="pending.storyLine">山海奇缘<span v-if="pending.storyChapter"> · 第 {{ pending.storyChapter }} 章</span></small></aside>
    <section class="encounter-story"><div v-if="!pending.npcPortrait" class="encounter-mark">缘</div><p class="encounter-text">{{ pending.text }}</p><div class="choice-options"><PixelButton v-for="option in pending.choices" :key="option.code" class="encounter-choice" :disabled="actionLocked || (option.costStones ?? 0) > (store.player?.spiritStones ?? 0)" @click="choice(option.code)"><span>{{ option.text }}</span><small v-if="(option.costStones ?? 0) > 0" class="choice-cost">消耗 {{ option.costStones }} 灵石</small><small v-if="(option.costStones ?? 0) > (store.player?.spiritStones ?? 0)" class="choice-insufficient">灵石不足</small></PixelButton></div><p v-if="error" class="error-text" role="alert">{{ error }}</p><small>此番奇遇已记入行囊，重返山海仍可续缘。</small></section>
  </div></PixelModal>
</div></template>
<style scoped>
.scene-stage-canvas { position: absolute; pointer-events: none; }
.scene-bg-image { display: block; width: 100%; height: 100%; image-rendering: pixelated; }
.scene .scene-stage-canvas .scene-actor { left: 50%; top: 88%; bottom: auto; height: 42%; max-height: none; width: auto; transform: translate(-50%, -100%); transform-origin: bottom center; }
.scene .scene-stage-canvas .scene-actor.actor-meditating { left: 61.9%; top: 72.5%; height: 31%; }
.scene-stage-canvas .actor-ground-shadow { position: absolute; left: 61.9%; top: 72.3%; width: 10.5%; height: 3.4%; transform: translate(-50%, -50%); background: radial-gradient(ellipse at center, rgba(8,22,18,.58) 0%, rgba(8,22,18,0) 72%); pointer-events: none; }
.scene .scene-stage-canvas .qi-particles { left: 61.9%; top: 71.5%; bottom: auto; transform: translate(-50%, -100%); }
/* Frame zero: the seat is centred at (588, 518) in 1280 × 720. */
.scene .scene-stage-canvas.live-cave .actor-meditating,
.scene-stage-canvas.live-cave .actor-ground-shadow { left: 45.9375%; top: 71.944444%; }
.furnace-entry { position: absolute; z-index: 2; right: 4%; top: 48%; display: grid; justify-items: center; gap: 4px; padding: 6px; color: #ffe29f; border: 1px solid #bd9e62; background: #102923df; font-size: 12px; box-shadow: 0 2px 0 #091e1b; }
.codex-entry { top: 50%; transform: translateY(-50%); padding: 8px; font-size: 13px; }
.codex-entry span { color: #c4d8b2; font-size: 10px; }
.furnace-entry img { width: clamp(32px, 4vw, 48px); image-rendering: pixelated; }
.furnace-entry:hover { background: #34504a; }
.encounter-layout { display:grid; grid-template-columns:minmax(0,1fr); gap:16px; align-items:start; }
.encounter-layout.has-npc { grid-template-columns:minmax(112px,136px) minmax(0,1fr); gap:16px; }
.encounter-npc { display:flex; flex-direction:column; align-items:center; gap:5px; padding:8px 7px; border:4px ridge #997448; background:linear-gradient(145deg,#33291d,#d2bd91 48%,#433322); color:#f0ddb2; text-align:center; box-shadow:inset 0 0 0 2px #33271b,0 2px 7px #1d160e88; }
.encounter-npc img { display:block; width:min(100%,128px); height:136px; object-fit:contain; image-rendering:pixelated; filter:drop-shadow(0 2px 1px #1b2118); }
.encounter-npc strong { font-size:12px; line-height:1.5; }
.encounter-npc > span { font-size:10px; line-height:1.5; color:#e2c98f; }
.encounter-npc small { display:block; margin:0; color:#fff0c4; font-size:9px; line-height:1.5; }
.encounter-story { min-width:0; }
.encounter-story > .encounter-text { color:#344838; line-height:2; }
.encounter-choice { width:100%; display:flex; flex-wrap:wrap; align-items:center; justify-content:space-between; gap:3px 10px; }
.encounter-choice > span:first-child { min-width:0; flex:1; }
.encounter-choice .choice-cost,.encounter-choice .choice-insufficient { margin:0; font-size:10px; line-height:1.4; color:#f5dfa4; }
.encounter-choice .choice-insufficient { flex-basis:100%; color:#ffc2a8; }
.secret-coming {
  justify-content: flex-start;
  height: auto;
  flex: none;
  padding: 20px;
  background-size: cover;
  background-position: center;
}
.secret-coming > img { width: 56px; height: 56px; margin-bottom: 6px; }
.secret-coming h2 { margin: 6px 0; line-height: 1.5; text-wrap: balance; }
.secret-coming > p { max-width: 100%; line-height: 1.6; }
.secret-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  width: min(100%, 880px);
  margin-top: 14px;
}
.secret-preview {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  padding: 10px 12px;
  border: 1px solid #917c4e;
  background: #10261e;
  color: #dcc496;
  font-size: 13px;
  line-height: 1.5;
}
.secret-preview strong { color: #ffe2a0; font-size: 16px; }
.secret-preview p { display: inline-flex; align-items: center; justify-content: center; gap: 6px; margin-top: auto; }
.secret-preview p img { flex: none; }
.secret-coming > .pixel-button { margin-top: 16px; }
@media (max-width: 700px) {
  .secret-grid { grid-template-columns: minmax(0, 1fr); }
}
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
