<script setup lang="ts">
import { assetUrl, actorAvatarPath, actorPortraitPath } from '../utils/assets'
import { idleCover } from '../utils/idleRewards'
import { useSceneBackground } from '../composables/useSceneBackground'
import { tabStorage } from '../services/authSession'
import { ref, computed, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore, useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import PixelBar from '../components/pixel/PixelBar.vue'
import GmPanel from '../components/GmPanel.vue'
import { useRaidStore } from '../stores/raid'
import RaidBattlePanel from '../components/RaidBattlePanel.vue'
import BattlePanel from '../components/battle/BattlePanel.vue'
import type { BattleSnapshot } from '../types/battle'
import { api } from '../api'
import { gameSocket } from '../services/gameSocket'
import { useChatStore } from '../stores/chat'
import ChatRoom from '../components/chat/ChatRoom.vue'
import { roots } from '../utils/spiritRoots'
import { alchemist, sectIdentity } from '../utils/sectIdentity'
import TribulationPanel from '../components/TribulationPanel.vue'
import StoryCodexModal from '../components/StoryCodexModal.vue'
import MailModal from '../components/MailModal.vue'
import PixelModal from '../components/pixel/PixelModal.vue'
import { normalizeBattle, record, text } from '../components/battle/battleSnapshot'
import { usePreferences } from '../composables/usePreferences'
import { provideActiveBattle } from '../composables/useActiveBattle'
import { capturePlayerDeath, forgetBattle, hasPlayerDied, holdBattleForDeath, isDeathSnapshot, playerDeath, rememberBattle, rememberDeathContext, resetPlayerDeath } from '../services/playerDeath'
import { nextStaminaSeconds, recoveredStamina } from '../utils/stamina'
const store = usePlayerStore(), auth = useAuthStore(), router = useRouter()
const badge = computed(() => alchemist(store.player?.alchemyRank))
const raids = useRaidStore()
const chat = useChatStore(), journal = useExploreStore()
const chatOpen = ref(false), gmOpen = ref(false)
const showChatBubble = ref(false)
watch([() => chat.unreadCount, chatOpen], ([count, open], [previous], onCleanup) => {
  showChatBubble.value = !open && count > previous
  if (!showChatBubble.value) return
  const timeout = setTimeout(() => { showChatBubble.value = false }, 3000)
  onCleanup(() => clearTimeout(timeout))
})
const profileOpen = ref(false), settingsOpen = ref(false), mailOpen = ref(false)
const preferences = usePreferences()
const mailPending = ref(false)
let mailRevision = 0
function updateCounts(value: unknown) {
  mailRevision++
  const counts = record(value)
  mailPending.value = Number(counts.unreadCount) > 0 || Number(counts.unclaimedCount) > 0
}
async function fetchCounts() {
  const revision = ++mailRevision
  try {
    const data = await api('/mails')
    if (revision === mailRevision && shellActive) updateCounts(data)
  } catch { /* Retry on reconnect or opening the inbox. */ }
}
const chatDrawer = ref<HTMLElement>(), chatTrigger = ref<HTMLButtonElement>()
const mainStage = ref<HTMLElement>(), dock = ref<HTMLElement>()
const gameData = useGameDataStore()
const routeScenes: Record<string, string> = {
  '/bag': '洞府静室', '/skills': '藏经阁', '/secret': '秘境试炼台',
  '/sect': '宗门大殿', '/market': '坊市长街',
  '/ranking': '天骄仙碑殿', '/tower': '锁妖塔',
}
const backdrop = useSceneBackground(() => {
  const path = router.currentRoute.value.path
  if (path === '/idle') {
    const region = gameData.bundle?.regions.find(r => r.code === store.player?.idleRegionCode)
    return assetUrl(idleCover(region))
  }
  const region = path === '/explore' && gameData.bundle?.regions.find(r => r.code === (journal.exploreRegionCode || store.player?.idleRegionCode))
  return assetUrl((region && region.background) || 'scenes/' + (routeScenes[path] ?? '秘境试炼台') + '.webp')
}, { keepPrevious: true })
const battle = ref<BattleSnapshot | null>(null), battleOpen = ref(false)
watch(() => [store.player, store.realm, battle.value?.regionCode, store.player?.activeTribulation] as const, () => {
  if (!store.player || hasPlayerDied()) return
  const gate = store.player.activeTribulation
  rememberDeathContext({ ...(gate ? { cause: 'TRIBULATION' as const, tribulationName: gate.name, totalWaves: gate.totalWaves } : {}),
    daoName: store.player.daoName, realmName: store.realm?.name, avatarCode: store.player.avatarCode,
    regionName: useGameDataStore().bundle?.regions.find(region => region.code === (battle.value?.regionCode || store.player?.idleRegionCode))?.name })
}, { immediate: true, flush: 'sync' })
watch(playerDeath, state => {
  if (!state) return
  battleUpdateSerial++; battleRestoreSerial++
  battle.value = state; battleOpen.value = true
  journal.codexOpen = chatOpen.value = gmOpen.value = profileOpen.value = settingsOpen.value = mailOpen.value = false
  raids.reset()
  auth.clear(true)
  gameSocket.stop(); chat.stop(false); clearInterval(timer)
}, { flush: 'sync' })
const inActiveBattle = computed(() => battle.value?.status === 'ACTIVE')
const waitingForFinalBattle = computed(() => !playerDeath.value && inActiveBattle.value && gameSocket.status.value === 'unauthenticated')
function reopenBattle() { if (inActiveBattle.value) battleOpen.value = true }
provideActiveBattle({ inActiveBattle: computed(() => raids.active || inActiveBattle.value),
  reopenBattle: () => { if (raids.active) raids.open = true; else reopenBattle() } })
async function answerInvite(accept: boolean) {
  if (!raids.invitation) return
  if (await raids.respond(raids.invitation.inviteId, accept) && accept) await router.push('/secret')
}
function leaveRaidPanel() {
  const ended = !raids.active
  raids.close()
  if (ended) void router.push('/secret')
}
let battleUpdateSerial = 0
let battleRestoreSerial = 0
function acceptBattle(state: BattleSnapshot): boolean {
  if (isDeathSnapshot(state)) { capturePlayerDeath(state); return true }
  if (hasPlayerDied()) return false
  const current = battle.value
  if (current?.battleId === state.battleId && (state.revision < current.revision
    || (current.status !== 'ACTIVE' && state.status === 'ACTIVE'))) return false
  battleUpdateSerial++
  battle.value = state
  rememberBattle(state)
  return true
}
function openBattle(event: Event) {
  const payload = (event as CustomEvent<unknown>).detail
  const state = normalizeBattle(payload, text(record(payload).battleId))
  if (!state) return
  if (acceptBattle(state) || battle.value?.battleId === state.battleId) battleOpen.value = true
}
async function restoreBattle() {
  if (hasPlayerDied() || !auth.token || gameSocket.status.value === 'unauthenticated') return
  const serial = battleUpdateSerial
  const request = ++battleRestoreSerial
  try {
    const result = await api<BattleSnapshot | null>('/battle/current')
    if (!shellActive || hasPlayerDied() || serial !== battleUpdateSerial || request !== battleRestoreSerial) return
    const wasActive = inActiveBattle.value
    if (result === null) {
      // The server can remove the battle just before its terminal WS frame arrives.
      if (wasActive) return
      forgetBattle()
      battleUpdateSerial++; battle.value = null; battleOpen.value = false
      return
    }
    const state = normalizeBattle(result, text(record(result).battleId))
    const changed = battle.value?.battleId !== state?.battleId
    if (!state || !acceptBattle(state)) return
    if (changed && (state.status === 'ACTIVE' || tabStorage.getItem('wangchen-battle-seen') !== state.battleId)) battleOpen.value = true
    if (!hasPlayerDied() && state.status !== 'ACTIVE' && (changed || wasActive)) void store.refresh().catch(() => {})
  } catch { /* The next gameplay action handles session expiry through the existing login flow. */ }
}
async function battleFinished(state?: BattleSnapshot) {
  if (state && isDeathSnapshot(state)) { capturePlayerDeath(state); return }
  if (hasPlayerDied()) return
  if (state && state.battleId === battle.value?.battleId) acceptBattle(state)
  await store.refresh().catch(() => {})
}
function closeBattle(state?: BattleSnapshot) {
  if (hasPlayerDied() || (state && isDeathSnapshot(state))) { if (state) capturePlayerDeath(state); battleOpen.value = true; return }
  if (state && state.battleId === battle.value?.battleId) acceptBattle(state)
  battleOpen.value = false
  const current = battle.value
  if (current && current.status !== 'ACTIVE') {
    tabStorage.setItem('wangchen-battle-seen', current.battleId)
    void router.push('/explore').catch(() => {})
  }
  void store.refresh().catch(() => {})
}
const clock = ref(Date.now())
const displayedStamina = computed(() => store.player ? recoveredStamina(store.player, clock.value) : 0)
const staminaHint = computed(() => { const p = store.player; return !p || displayedStamina.value >= p.maxStamina ? '精力已满' : `${nextStaminaSeconds(p, clock.value)} 秒后恢复 1 点精力` })
let timer: ReturnType<typeof setInterval>
let shellActive = false
let unsubscribeBattle: (() => void) | undefined
let unsubscribeBattleStatus: (() => void) | undefined
function stopConnection() { gameSocket.stop(); chat.stop() }
function startConnection() { if (auth.token && !hasPlayerDied()) { chat.start(); gameSocket.start(auth.token) } }
function pageHide() { if (!holdBattleForDeath()) gameSocket.stop() }
function pageShow() { if (shellActive && !hasPlayerDied() && !(holdBattleForDeath() && gameSocket.status.value === 'unauthenticated')) { startConnection(); void restoreBattle() } }
function visibilityChange() { if (document.visibilityState === 'visible') pageShow() }
function drawerKey(event: KeyboardEvent) {
  if (!chatOpen.value || event.defaultPrevented || document.querySelector('.modal-wrap,.battle-panel')) return
  if (event.key === 'Escape') { event.preventDefault(); chatOpen.value = false; return }
  if (event.key !== 'Tab') return
  const elements = Array.from(chatDrawer.value?.querySelectorAll<HTMLElement>('button:not(:disabled),textarea:not(:disabled),[tabindex="0"]') ?? [])
    .filter(element => element.getClientRects().length > 0)
  const first = elements[0], last = elements.at(-1)
  if (!first || !last) return
  if (event.shiftKey && (document.activeElement === first || !chatDrawer.value?.contains(document.activeElement))) { event.preventDefault(); last.focus() }
  else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus() }
}
watch(chatOpen, async open => {
  await nextTick()
  if (open) chatDrawer.value?.querySelector<HTMLElement>('button:not(:disabled)')?.focus()
  else chatTrigger.value?.focus({ preventScroll: true })
})
watch([() => router.currentRoute.value.path, () => router.currentRoute.value.query.trial], async () => {
  chatOpen.value = false
  if (shellActive && router.currentRoute.value.path === '/explore') void restoreBattle()
  await nextTick()
  if (mainStage.value) mainStage.value.scrollTop = 0
  dock.value?.querySelector('.router-link-active')?.scrollIntoView({ block: 'nearest', inline: 'nearest' })
}, { immediate: true })
watch(() => auth.token, token => { if (hasPlayerDied()) return; if (!token) stopConnection(); else if (shellActive) { chat.stop(); startConnection() } }, { flush: 'sync' })
onMounted(() => {
  shellActive = true
  void raids.restore()
  void raids.refresh()
  timer = setInterval(() => { clock.value = Date.now() }, 1000)
  window.addEventListener('wangchen-battle', openBattle)
  window.addEventListener('pagehide', pageHide)
  window.addEventListener('pageshow', pageShow)
  document.addEventListener('visibilitychange', visibilityChange)
  window.addEventListener('keydown', drawerKey)
  unsubscribeBattle = gameSocket.subscribe(message => {
    raids.receive(message)
    if (message.type === 'MAIL_NOTIFY') updateCounts(message.payload)
    if (message.type === 'SECT_UPDATE') void store.refresh().catch(() => {})
    if (message.type !== 'BATTLE_UPDATE') return
    const state = normalizeBattle(message.payload, text(record(message.payload).battleId))
    if (!state) return
    const changed = battle.value?.battleId !== state.battleId
    if (!acceptBattle(state)) return
    if (changed && state.status === 'ACTIVE') battleOpen.value = true
    if (!hasPlayerDied() && state.status !== 'ACTIVE') void store.refresh().catch(() => {})
  })
  unsubscribeBattleStatus = gameSocket.onStatusChange(status => {
    if (shellActive && status === 'connected') { void restoreBattle(); void fetchCounts(); void raids.restore(); void raids.refresh() }
  })
  startConnection()
  void fetchCounts()
  void restoreBattle()
})
onBeforeUnmount(() => {
  shellActive = false
  raids.reset()
  stopConnection()
  unsubscribeBattle?.()
  unsubscribeBattleStatus?.()
  clearInterval(timer)
  window.removeEventListener('wangchen-battle', openBattle)
  window.removeEventListener('pagehide', pageHide)
  window.removeEventListener('pageshow', pageShow)
  document.removeEventListener('visibilitychange', visibilityChange)
  window.removeEventListener('keydown', drawerKey)
})
const avatar = computed(() => actorAvatarPath(store.player?.avatarCode ?? ''))
const statLabels: Record<string, string> = { maxHp: '气血', maxMp: '灵力', atk: '攻击', def: '防御', spd: '身法' }
const elixirs = computed(() => (gameData.bundle?.items ?? []).filter(i => i.useEffect?.type === 'PERMANENT_STAT').map(item => {
  const count = store.player?.elixirUsage?.[item.code] ?? 0, limit = item.useEffect?.maxUseCount ?? 10
  const available = count < limit && store.player?.items.some(i => i.status === 'BAG' && i.itemCode === item.code && i.quantity > 0)
  const gain = Object.entries(item.useEffect?.stats ?? {}).map(([key, n]) => statLabels[key] + ' +' + n * count).join(' · ')
  return { item, count, limit, available, gain }
}))
const totalGains = computed(() => Object.keys(statLabels).map(key => {
  const gain = elixirs.value.reduce((sum, e) => sum + (e.item.useEffect?.stats?.[key as keyof import('../types').Stats] ?? 0) * e.count, 0)
  return statLabels[key] + ' +' + gain
}))
const totalUsed = computed(() => elixirs.value.reduce((n, e) => n + e.count, 0))
const totalLimit = computed(() => elixirs.value.reduce((n, e) => n + e.limit, 0))
const navs = [
  { path: 'idle', label: '洞府' }, { path: 'explore', label: '历练' }, { path: 'bag', label: '储物' },
  { path: 'skills', label: '功法' }, { path: 'ranking', label: '天骄' }, { path: 'secret', label: '秘境' },
  { path: 'market', label: '坊市' }, { path: 'sect', label: '宗门' },
]
async function logout() { if (hasPlayerDied() || waitingForFinalBattle.value) return; stopConnection(); await auth.logout().catch(() => {}); await router.push('/login') }
async function reincarnate() {
  if (!hasPlayerDied()) return
  stopConnection(); auth.clear(); useExploreStore().logs = []
  battleUpdateSerial++; battleRestoreSerial++
  resetPlayerDeath()
  store.player = null; battle.value = null; battleOpen.value = false
  tabStorage.removeItem('wangchen-battle-seen')
  await router.replace('/login?mode=register&reincarnated=1')
}
</script>
<template>
  <TribulationPanel v-if="store.player && !playerDeath" /><main v-if="store.player" class="game-layout" :data-area="$route.path.slice(1)">
  <Transition name="landscape">
    <div :key="backdrop" class="mountain-scene" :style="{ backgroundImage: 'url(' + backdrop + ')' }" aria-hidden="true"></div>
  </Transition>
  <header class="topbar">
    <div class="identity">
      <button class="avatar-frame" aria-label="查看修士详情" title="查看修士详情" @click="profileOpen = true"><img :src="avatar" alt="修士头像" /></button>
      <div><strong>{{ store.player.daoName }}</strong><div class="identity-meta"><span class="realm-badge seal">{{ store.realm?.name }}</span><small>{{ roots[store.player.spiritRoot] ?? store.player.spiritRoot }}灵根</small></div></div>
    </div>
    <div class="top-bars"><PixelBar label="气血" kind="hp" :value="store.player.hp" :max="store.player.maxHp" /><PixelBar label="灵力" kind="mp" :value="store.player.mp" :max="store.player.maxMp" /><PixelBar label="修为" kind="exp" :value="store.player.exp" :max="store.realm?.expRequired ?? 1" /></div>
    <div class="top-resources">
      <span title="灵石"><img :src="assetUrl('icons/hud-spirit-stone.svg')" alt="灵石" />{{ store.player.spiritStones.toLocaleString() }}</span>
      <span :title="staminaHint"><img :src="assetUrl('icons/hud-stamina.svg')" alt="精力" />{{ displayedStamina }} / {{ store.player.maxStamina }}</span>
    </div>
    <div class="topbar-actions">
      <button class="utility-button mail-entry" :class="{ 'has-mail': mailPending }" :aria-label="mailPending ? '山门飞书，有新信或附件' : '山门飞书'" title="山门飞书" @click="mailOpen = true"><img :src="assetUrl('icons/hud-mail.svg')" alt="" /></button>
      <button class="utility-button" :aria-pressed="preferences.sound" :aria-label="preferences.sound ? '关闭音效' : '开启音效'" title="音效" @click="preferences.sound = !preferences.sound"><img :src="assetUrl(preferences.sound ? 'icons/hud-sound-on.svg' : 'icons/hud-sound-off.svg')" alt="" /></button>
      <button class="utility-button" aria-label="打开设置" title="设置" @click="settingsOpen = true"><img :src="assetUrl('icons/hud-settings.svg')" alt="" /></button>
      <button v-if="auth.role === 'GM'" class="gm-entry text-button" aria-label="打开 GM 调试" @click="gmOpen = true">天机阁</button>
      <button class="logout text-button" @click="logout">离山</button>
    </div>
  </header>
  <nav ref="dock" class="mountain-dock" aria-label="山海行囊">
    <RouterLink v-for="nav in navs" :key="nav.path" :to="'/' + nav.path">
      <img :src="assetUrl('icons/nav-' + nav.path + '.svg')" alt="" />{{ nav.label }}
    </RouterLink>
  </nav>
  <section ref="mainStage" class="main-stage"><div v-if="!playerDeath && chat.connection === 'unauthenticated'" class="error-banner" role="alert"><template v-if="waitingForFinalBattle">会话已中断，正在等候最终战况，请留在此处。</template><template v-else>会话已失效，请重新登录。<button @click="logout">返回山门</button></template></div><button v-if="inActiveBattle && !battleOpen" class="battle-return pixel-button" @click="reopenBattle">正在激战中 · 点击返回战局</button><button v-if="raids.active && !raids.open" class="battle-return pixel-button" @click="raids.open = true">正在秘境激战 · 点击返回战阵</button><RouterView v-if="!playerDeath" /></section>
  <div class="chat-launch">
    <button ref="chatTrigger" :class="{ 'chat-unread': chat.unreadCount }"
      :aria-label="chat.unreadCount ? '打开传音，有新消息' : '打开传音'" aria-controls="game-chat" :aria-expanded="chatOpen" @click="chatOpen = !chatOpen">
      山海传音 · {{ chat.online.count }}
    </button>
    <button class="codex-link" @click="journal.codexOpen = true">山海奇缘录</button>
    <span role="status"><span v-if="showChatBubble" class="chat-bubble">新消息</span></span>
  </div>
  <div v-if="chatOpen" class="chat-drawer-backdrop" aria-hidden="true" @click="chatOpen = false"></div>
  <aside id="game-chat" ref="chatDrawer" class="chat-sidebar" :class="{ 'is-open': chatOpen }" :inert="!chatOpen" role="dialog" aria-modal="true" aria-label="山海传音">
    <ChatRoom :open="chatOpen" @close="chatOpen = false" />
  </aside>
  <StoryCodexModal v-if="journal.codexOpen" @close="journal.codexOpen = false" />
  <PixelModal v-if="profileOpen" title="修士命簿" dismissible @close="profileOpen = false"><div class="profile-heading"><img :src="actorPortraitPath(store.player.avatarCode)" alt="修士形象" /><div><h3>{{ store.player.daoName }}</h3><p>{{ store.realm?.name }} · {{ roots[store.player.spiritRoot] ?? store.player.spiritRoot }}灵根</p><p><img v-if="badge" class="profile-badge" :src="assetUrl('icons/' + badge.icon)" alt="" width="24" height="24" />{{ sectIdentity(store.player) }}</p><small>身在 {{ store.player.unlockedRegions.find(region => region.code === store.player!.idleRegionCode)?.name ?? '灵泉洞府' }} 修行</small></div></div><dl class="profile-stats"><div v-for="entry in [{label:'气血',value:store.player.hp + ' / ' + store.player.maxHp},{label:'灵力',value:store.player.mp + ' / ' + store.player.maxMp},{label:'攻击',value:store.player.atk},{label:'防御',value:store.player.def},{label:'身法',value:store.player.spd},{label:'精力',value:displayedStamina + ' / ' + store.player.maxStamina}]" :key="entry.label"><dt>{{ entry.label }}</dt><dd>{{ entry.value }}</dd></div></dl>
    <section class="elixir-summary">
      <header><strong>丹药淬体 · 永久加成</strong><span>共服 {{ totalUsed }} / {{ totalLimit }} 颗</span></header>
      <div v-if="totalUsed" class="elixir-gains"><span v-for="gain in totalGains" :key="gain">{{ gain }}</span></div>
      <p v-else class="detail-muted">尚未服用永久属性丹，可于炼丹炉炼制或山海奇遇获取</p>
      <div class="elixir-grid">
        <div v-for="e in elixirs" :key="e.item.code" class="elixir-progress">
          <img :src="assetUrl('icons/' + e.item.icon)" alt="" width="24" height="24" />{{ e.item.name }}
          <div>{{ e.count }} / {{ e.limit }}<progress :value="e.count" :max="e.limit" :aria-label="e.item.name" /></div>
          <div>{{ e.gain }}<button v-if="e.available" @click="profileOpen = false; router.push('/bag')">背包有存 →</button></div>
        </div>
      </div>
    </section>
    <p class="detail-muted">{{ staminaHint }}</p></PixelModal>
  <PixelModal v-if="settingsOpen" title="修行设置" dismissible @close="settingsOpen = false"><div class="settings-options"><label><span><strong>界面音效</strong><small>按键与指令的轻声反馈</small></span><input v-model="preferences.sound" type="checkbox" /></label><label><span><strong>动态场景视频</strong><small>默认水墨静图，仅部分场景支持视频</small></span><input v-model="preferences.dynamicVideo" type="checkbox" /></label><label><span><strong>减少动态效果</strong><small>关闭灵气、闪光与界面过渡，始终遵循系统偏好</small></span><input v-model="preferences.reduceMotion" type="checkbox" /></label></div><div class="shortcut-guide"><h3>临阵指令</h3><p><kbd>1–4</kbd> 神通　<kbd>Q W E</kbd> 丹药　<kbd>B</kbd> 丹匣</p><p><kbd>A</kbd> 普攻　<kbd>R</kbd> 逃跑　<kbd>Esc</kbd> 收起</p><small>输入文字或打开其他弹窗时不会触发战斗快捷键。</small><p class="eyebrow">v2.1.0 · 水墨山海</p></div><button v-if="auth.role === 'GM'" class="pixel-button more-settings" @click="settingsOpen = false; gmOpen = true">天机阁 · GM 调试</button><button class="pixel-button more-settings" @click="settingsOpen = false; mailOpen = true">山门飞书{{ mailPending ? ' · 有新信或附件' : '' }}</button></PixelModal>
  <MailModal v-if="mailOpen" @counts="updateCounts" @close="mailOpen = false" />
  <GmPanel v-if="gmOpen && auth.role === 'GM'" @close="gmOpen = false" />
  <RaidBattlePanel v-if="raids.open && raids.raid" :key="raids.raid.raidId" :raid="raids.raid" @close="leaveRaidPanel" />
  <PixelModal v-if="raids.invitation && !raids.team && !playerDeath" title="秘境邀战" dismissible @close="raids.invitation = null">
    <div class="raid-invite">
      <img width="54" :src="assetUrl('icons/hud-recruit.svg')" alt="" />
      <strong>{{ raids.invitation.leaderName }} · {{ raids.invitation.leaderRealm }}</strong>
      <p>邀你共讨{{ raids.invitation.regionName }} · 房号 {{ raids.invitation.teamCode }}</p>
      <p>{{ raids.invitation.title }}</p>
      <p v-if="raids.error" role="alert">{{ raids.error }}</p>
      <button class="pixel-button" :disabled="raids.busy" @click="answerInvite(true)">入队共战</button>
      <button class="text-button" :disabled="raids.busy" @click="answerInvite(false)">婉拒</button>
    </div>
  </PixelModal>
  <BattlePanel v-if="battleOpen && battle" :battle-id="battle.battleId" :initial-snapshot="battle" @close="closeBattle" @finished="battleFinished" @reincarnate="reincarnate" />
</main></template>
<style scoped>

.has-mail { position: relative; }
.has-mail::after { content: ''; position: absolute; top: 0; right: 0; border: 1px solid #ffe2ac; width: 9px; height: 9px; background:var(--cinnabar-hover); border-radius: 50%; }

:global(.modal-wrap:has(.elixir-summary)) { max-width: 706px; }
.codex-link { background: none; padding: 6px 0; border: none; color: #e0c17c; font-size: 12px; }
.elixir-summary { border-top: 2px solid #af9257; padding-top: 12px; color:var(--text-primary); font-size: 12px; }
.elixir-summary header, .elixir-gains { display: flex; flex-wrap: wrap; gap: 6px; justify-content: space-between; align-items: center; }
.elixir-summary strong { font-size: 14px; }
.elixir-gains { margin-top: 10px; justify-content: flex-start; }
.elixir-gains span { padding: 4px 6px; border: 1px solid #998652; background:#172127de; color:#a1e4bf; }
.elixir-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px; margin: 10px 0; }
.elixir-progress { min-height: 42px; display: grid; grid-template-columns: 24px auto minmax(36px,1fr) minmax(0,1.6fr); align-items: center; gap: 6px; padding: 2px 5px; font-size: 11px; background: #86683917; border: 1px solid #ad956688; }
.elixir-progress div { text-align: center; color:#a1e4bf; }
.elixir-progress progress { display: block; width: 100%; height: 6px; margin-top: 3px; accent-color: #3b7558; }
.elixir-progress button { display: block; font-size: 10px; padding: 1px 4px; background: #264f3f; color: #ffebad; border: 1px solid #b7904f; }
@media(max-width: 640px) { .elixir-grid { grid-template-columns: 1fr; } }
.battle-return { width: 100%; flex-shrink: 0; color: #f5d487; border-color: #ba9653; background: #433222; margin-bottom: 8px; padding: 10px; }
</style>

<style scoped>
.raid-invite { text-align:center; line-height:2; color:var(--text-primary); overflow-wrap:anywhere; }
.raid-invite img { display:block; margin:6px auto; image-rendering:auto; }
.raid-invite button { margin:8px; }
</style>
