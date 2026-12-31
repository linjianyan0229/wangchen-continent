<script setup lang="ts">
import { assetUrl, actorAvatarPath, actorPortraitPath } from '../utils/assets'
import { tabStorage } from '../services/authSession'
import { ref, computed, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore, useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import PixelPanel from '../components/pixel/PixelPanel.vue'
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
const profileOpen = ref(false), settingsOpen = ref(false), moreOpen = ref(false), mailOpen = ref(false)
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
const mainStage = ref<HTMLElement>()
const compact = ref(window.innerWidth < 1024)
function resize() { compact.value = window.innerWidth < 1024; if (!compact.value) chatOpen.value = false }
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
  journal.codexOpen = chatOpen.value = gmOpen.value = profileOpen.value = settingsOpen.value = moreOpen.value = mailOpen.value = false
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
watch(chatOpen, async open => { if (!open) { await nextTick(); chatTrigger.value?.focus() } })
watch(() => router.currentRoute.value.path, async () => {
  moreOpen.value = false; chatOpen.value = false
  if (shellActive && router.currentRoute.value.path === '/explore') void restoreBattle()
  await nextTick()
  if (mainStage.value) mainStage.value.scrollTop = 0
})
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
  window.addEventListener('resize', resize)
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
  window.removeEventListener('resize', resize)
})
const gameData = useGameDataStore()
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
  { path: 'idle', label: '洞府修行', icon: '炼丹炉.png' }, { path: 'explore', label: '外出历练', icon: '青锋剑气.png' },
  { path: 'bag', label: '储物袋', icon: '储物袋.png' }, { path: 'skills', label: '功法神通', icon: '功法书卷.png' },
  { path: 'ranking', label: '天骄榜', icon: '天骄玉碑.png' },
  { path: 'secret', label: '秘境组队', icon: '秘境古钥.png' }, { path: 'market', label: '坊市', icon: '坊市秤砣.png' }, { path: 'sect', label: '宗门', icon: '宗门令牌.png' },
  { path: 'solo-dungeon', label: '单人副本', icon: '孤星试炼令.png' },
]
const moreDescriptions: Record<string, string> = {
  ranking: '在世天骄 · 英灵碑', secret: '组队远征 · 共讨首领', market: '寄售珍宝 · 一口价',
  sect: '同门共修 · 灵脉供奉', 'solo-dungeon': '单人闯关 · 首通扫荡',
}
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
  <TribulationPanel v-if="store.player && !playerDeath" /><main v-if="store.player" class="game-layout">
  <header class="topbar pixel-panel">
    <div class="identity">
      <button class="avatar-frame" aria-label="查看修士详情" title="查看修士详情" @click="profileOpen = true"><img :src="avatar" alt="修士头像" /></button>
      <div><strong>{{ store.player.daoName }}</strong><div class="identity-meta"><span class="realm-badge">{{ store.realm?.name }}</span><small>{{ roots[store.player.spiritRoot] ?? store.player.spiritRoot }}灵根</small></div></div>
    </div>
    <div class="top-bars"><PixelBar label="气血" kind="hp" :value="store.player.hp" :max="store.player.maxHp" /><PixelBar label="灵力" kind="mp" :value="store.player.mp" :max="store.player.maxMp" /><PixelBar label="修为" kind="exp" :value="store.player.exp" :max="store.realm?.expRequired ?? 1" /></div>
    <div class="top-resources"><div><img :src="assetUrl('icons/灵石.png')" alt="" /><span>灵石 <strong>{{ store.player.spiritStones.toLocaleString() }}</strong></span></div><div :title="staminaHint"><span class="stamina-symbol">◇</span><span>精力 <strong>{{ displayedStamina }}<small> / {{ store.player.maxStamina }}</small></strong></span></div></div>
    <div class="topbar-actions">
      <button ref="chatTrigger" class="mobile-chat pixel-button" aria-label="打开传音" aria-controls="game-chat" :aria-expanded="chatOpen" :title="'在线道友 ' + chat.online.count" @click="chatOpen = true">传音 {{ chat.online.count > 99 ? '99+' : chat.online.count }}</button>
      <button class="utility-button mail-entry" :class="{ 'has-mail': mailPending }" :aria-label="mailPending ? '山门飞书，有新信或附件' : '山门飞书'" title="山门飞书" @click="mailOpen = true"><img :src="assetUrl('icons/山门飞书.png')" alt="" /></button><button class="utility-button sound-entry" :aria-pressed="preferences.sound" :aria-label="preferences.sound ? '关闭音效' : '开启音效'" :title="preferences.sound ? '音效已开' : '音效已关'" @click="preferences.sound = !preferences.sound">{{ preferences.sound ? '♪' : '♩' }}</button><button class="utility-button" aria-label="打开设置" title="设置" @click="settingsOpen = true">⚙</button><button v-if="auth.role === 'GM'" class="gm-entry text-button" aria-label="打开 GM 调试" @click="gmOpen = true">天机阁</button><button class="logout text-button" @click="logout">离山</button>
    </div>
  </header>
  <aside class="navigation"><RouterLink to="/idle" class="game-wordmark"><strong>望尘</strong><small>问道山海</small></RouterLink><nav><RouterLink v-for="nav in navs" :key="nav.path" :to="'/' + nav.path"><img :src="assetUrl('icons/' + nav.icon)" alt="" /><span>{{ nav.label }}</span><small v-if="nav.path === 'market' || nav.path === 'sect'">Ⅱ</small></RouterLink></nav><div class="navigation-bottom"><span>同修之章</span><small>v1.0.0 · 境界飞升</small></div></aside>
  <section ref="mainStage" class="main-stage"><div v-if="!playerDeath && chat.connection === 'unauthenticated'" class="error-banner" role="alert"><template v-if="waitingForFinalBattle">会话已中断，正在等候最终战况，请留在此处。</template><template v-else>会话已失效，请重新登录。<button @click="logout">返回山门</button></template></div><button v-if="inActiveBattle && !battleOpen" class="battle-return pixel-button" @click="reopenBattle">正在激战中 · 点击返回战局</button><button v-if="raids.active && !raids.open" class="battle-return pixel-button" @click="raids.open = true">正在秘境激战 · 点击返回战阵</button><RouterView v-if="!playerDeath" /></section>
  <div v-if="chatOpen" class="chat-drawer-backdrop" aria-hidden="true" @click="chatOpen = false"></div>
  <aside id="game-chat" ref="chatDrawer" class="chat-sidebar" :class="{ 'is-open': chatOpen }" :role="compact && chatOpen ? 'dialog' : undefined" :aria-modal="compact && chatOpen ? true : undefined" aria-label="山海传音"><ChatRoom :open="chatOpen" @close="chatOpen = false" /><PixelPanel class="journey-note"><div class="eyebrow">修行手札</div><h3>道心如水，静待潮生。</h3><p>洞府所得可收功领取；修为积累，仙途渐进。</p><button class="codex-link" @click="journal.codexOpen = true">翻阅山海奇缘录 →</button></PixelPanel></aside>
  <button class="mobile-more" aria-label="打开山海行囊" @click="moreOpen = true"><span aria-hidden="true">◇</span>山海</button>
  <PixelModal v-if="moreOpen" title="山海行囊" dismissible @close="moreOpen = false"><p class="detail-muted">卷中山海，随心前往。</p><nav class="more-links" aria-label="更多山海入口"><RouterLink v-for="nav in navs.slice(4)" :key="nav.path" :to="'/' + nav.path"><img :src="assetUrl('icons/' + nav.icon)" alt="" /><span>{{ nav.label }}</span><small>{{ moreDescriptions[nav.path] }}</small></RouterLink><button class="more-mail-link" @click="moreOpen = false; journal.codexOpen = true"><img :src="assetUrl('icons/功法书卷.png')" alt="" /><span>山海奇缘录</span><small>人物图鉴 {{ journal.met }} · 连续奇缘</small></button><button class="more-mail-link" :class="{ 'has-mail': mailPending }" @click="moreOpen = false; mailOpen = true"><img :src="assetUrl('icons/山门飞书.png')" alt="" /><span>山门飞书</span><small>{{ mailPending ? '有新信或待领附件' : '查看来信与附件' }}</small></button></nav><button class="pixel-button more-settings" @click="moreOpen = false; settingsOpen = true">修行设置</button></PixelModal>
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
  <PixelModal v-if="settingsOpen" title="修行设置" dismissible @close="settingsOpen = false"><div class="settings-options"><label><span><strong>像素音效</strong><small>按键与指令的轻声反馈</small></span><input v-model="preferences.sound" type="checkbox" /></label><label><span><strong>动态场景视频</strong><small>省流或减少动态效果时使用静图</small></span><input v-model="preferences.dynamicVideo" type="checkbox" /></label><label><span><strong>减少动态效果</strong><small>关闭灵气、闪光与界面过渡；始终遵循系统偏好</small></span><input v-model="preferences.reduceMotion" type="checkbox" /></label></div><div class="shortcut-guide"><h3>临阵指令</h3><p><kbd>1–4</kbd> 神通　<kbd>Q W E</kbd> 丹药</p><p><kbd>A</kbd> 普攻　<kbd>R</kbd> 逃跑　<kbd>Esc</kbd> 收起</p><small>输入文字或打开其他弹窗时不会触发战斗快捷键。</small></div><button v-if="auth.role === 'GM'" class="pixel-button more-settings" @click="settingsOpen = false; gmOpen = true">天机阁 · GM 调试</button><button class="pixel-button more-settings" @click="settingsOpen = false; mailOpen = true">山门飞书{{ mailPending ? ' · 有新信或附件' : '' }}</button></PixelModal>
  <MailModal v-if="mailOpen" @counts="updateCounts" @close="mailOpen = false" />
  <GmPanel v-if="gmOpen && auth.role === 'GM'" @close="gmOpen = false" />
  <RaidBattlePanel v-if="raids.open && raids.raid" :key="raids.raid.raidId" :raid="raids.raid" @close="leaveRaidPanel" />
  <PixelModal v-if="raids.invitation && !raids.team && !playerDeath" title="秘境邀战" dismissible @close="raids.invitation = null">
    <div class="raid-invite">
      <img width="54" :src="assetUrl('icons/组队战旗.png')" alt="" />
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
.mail-entry img { width: 26px; vertical-align: middle; image-rendering: pixelated; }
.more-mail-link { display: grid; grid-template-columns: 40px minmax(0, 1fr); align-items: center; gap: 3px 12px; width: 100%; padding: 10px 12px; border: 1px solid #a68c5c; background: #c8b58c77; color: #3e5238; text-align: left; font: inherit; cursor: pointer; }
.more-mail-link img { grid-row: span 2; width: 40px; height: 40px; object-fit: contain; image-rendering: pixelated; }
.more-mail-link small { margin: 0; font-size: 11px; }
.more-mail-link.has-mail::after { top: 8px; right: 8px; }
.has-mail { position: relative; }
.has-mail::after { content: ''; position: absolute; top: 0; right: 0; border: 1px solid #ffe2ac; width: 9px; height: 9px; background: #d3422f; border-radius: 50%; }

:global(.modal-wrap:has(.elixir-summary)) { max-width: 706px; }
.codex-link { background: none; padding: 6px 0; border: none; color: #e0c17c; font-size: 12px; }
.elixir-summary { border-top: 2px solid #af9257; padding-top: 12px; color: #614726; font-size: 12px; }
.elixir-summary header, .elixir-gains { display: flex; flex-wrap: wrap; gap: 6px; justify-content: space-between; align-items: center; }
.elixir-summary strong { font-size: 14px; }
.elixir-gains { margin-top: 10px; justify-content: flex-start; }
.elixir-gains span { padding: 4px 6px; border: 1px solid #998652; background: #f5e5b9; color: #23523f; }
.elixir-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 5px; margin: 10px 0; }
.elixir-progress { min-height: 42px; display: grid; grid-template-columns: 24px auto minmax(36px,1fr) minmax(0,1.6fr); align-items: center; gap: 6px; padding: 2px 5px; font-size: 11px; background: #86683917; border: 1px solid #ad956688; }
.elixir-progress div { text-align: center; color: #31573d; }
.elixir-progress progress { display: block; width: 100%; height: 6px; margin-top: 3px; accent-color: #3b7558; }
.elixir-progress button { display: block; font-size: 10px; padding: 1px 4px; background: #264f3f; color: #ffebad; border: 1px solid #b7904f; }
@media(max-width: 640px) { .elixir-grid { grid-template-columns: 1fr; } }
.battle-return { width: 100%; flex-shrink: 0; color: #f5d487; border-color: #ba9653; background: #433222; margin-bottom: 8px; padding: 10px; }.chat-drawer-backdrop{display:none}@media(max-width:1023px){.chat-drawer-backdrop{display:block;position:fixed;inset:0;z-index:49;background:#0009}.chat-sidebar{bottom:0;width:min(380px,96vw);padding:12px 12px max(12px,env(safe-area-inset-bottom));height:100dvh;box-sizing:border-box;z-index:50}.chat-sidebar .journey-note{display:none}}</style>

<style scoped>
.raid-invite { text-align:center; line-height:2; color:#503c22; overflow-wrap:anywhere; }
.raid-invite img { display:block; margin:6px auto; image-rendering:pixelated; }
.raid-invite button { margin:8px; }
</style>
