<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type { ComponentPublicInstance } from 'vue'
import { useVirtualizer } from '@tanstack/vue-virtual'
import { useChatStore } from '../../stores/chat'
import { useGameDataStore } from '../../stores/game'
import { onlinePlayerDisplay, unicodeLength } from '../../types/chat'
import type { ChatChannel } from '../../types/chat'
import PixelPanel from '../pixel/PixelPanel.vue'
import PixelModal from '../pixel/PixelModal.vue'
import { playerDeath } from '../../services/playerDeath'

const props = defineProps<{ open?: boolean }>()
const emit = defineEmits<{ close: [] }>()
const chat = useChatStore(), data = useGameDataStore()
const scroll = ref<HTMLElement | null>(null), input = ref<HTMLTextAreaElement | null>(null)
const drafts = ref({ WORLD: '', SECT: '', SYSTEM: '', TEAM: '' })
const draft = computed({ get: () => drafts.value[chat.selected], set: (value: string) => { drafts.value[chat.selected] = value } })
const composing = ref(false), onlineOpen = ref(false), clock = ref(Date.now()), atBottom = ref(true), unread = ref(0)
watch(playerDeath, state => { if (state) { onlineOpen.value = false; drafts.value = { WORLD: '', SECT: '', SYSTEM: '', TEAM: '' } } }, { flush: 'sync' })
watch(() => chat.teamId, () => { drafts.value.TEAM = ''; unread.value = 0 }, { flush: 'sync' })
watch(() => chat.sectId, () => {
  drafts.value.SECT = ''
  if (chat.selected === 'SECT') { composing.value = false; unread.value = 0; atBottom.value = true }
}, { flush: 'sync' })
const timer = setInterval(() => { clock.value = Date.now() }, 100)
onBeforeUnmount(() => clearInterval(timer))
const state = computed(() => chat.channels[chat.selected])
const rows = computed(() => state.value.messages)
const length = computed(() => unicodeLength(draft.value))
const cooldown = computed(() => Math.max(0, chat.cooldownUntil - clock.value))
const inSectTab = computed(() => chat.selected === 'SECT')
const mutedSeconds = computed(() => Math.max(0, Math.ceil((chat.mutedUntil - clock.value) / 1000)))
const writable = computed(() => chat.connected && !mutedSeconds.value && (chat.selected === 'WORLD'
  || (chat.selected === 'TEAM' && !!chat.teamId)
  || (inSectTab.value && !!chat.sectId && !chat.checkingSect)))
const placeholder = computed(() => chat.selected === 'SYSTEM' ? '山门告示 · 只读频道'
  : chat.selected === 'TEAM' ? chat.teamId ? '仅队友可见，Enter 发送' : '请先加入队伍'
  : inSectTab.value ? chat.checkingSect ? '正在核对宗门…' : chat.sectId ? '仅同门可见，Enter 发送' : '入宗后可与同门传音'
  : '与道友传音，Enter 发送')
const emptyLabel = computed(() => chat.selected === 'SYSTEM' ? '暂无山门告示' : !inSectTab.value ? '山海静候，道友可先传音。'
  : !chat.connected ? '连接恢复后将同步宗门传音。' : chat.checkingSect ? '正在核对宗门…'
  : chat.sectId ? '暂无同门传音。' : '尚未加入宗门，请先前往仙门入宗。')
const canSend = computed(() => writable.value && !composing.value && !!draft.value.trim() && length.value <= 500 && cooldown.value === 0)
const connectionLabel = computed(() => ({ idle: '待连接', connecting: '正在连接', connected: '传音已连通', reconnecting: '断线重连中', offline: '网络已断开', unauthenticated: '会话失效，请重新登录', closed: '连接已关闭', dead: '此世传音已终' })[chat.connection])
const players = computed(() => chat.online.players.map(player => onlinePlayerDisplay(player, data.bundle)))
const virtualizer = useVirtualizer(computed(() => ({
  count: rows.value.length, getScrollElement: () => scroll.value, estimateSize: () => 92, overscan: 6,
  getItemKey: (index: number) => rows.value[index]?.id ?? `empty-${index}`,
})))
const virtualRows = computed(() => virtualizer.value.getVirtualItems().filter(row => row.index < rows.value.length))
const totalHeight = computed(() => virtualizer.value.getTotalSize())
function measure(element: Element | ComponentPublicInstance | null) {
  if (element instanceof HTMLElement) virtualizer.value.measureElement(element)
}
function onScroll() {
  const element = scroll.value
  if (!element) return
  atBottom.value = element.scrollHeight - element.scrollTop - element.clientHeight < 60
  if (atBottom.value) unread.value = 0
}
async function bottom() {
  await nextTick()
  if (rows.value.length) virtualizer.value.scrollToIndex(rows.value.length - 1, { align: 'end' })
  atBottom.value = true
  unread.value = 0
}
function choose(channel: ChatChannel) {
  composing.value = false
  chat.selected = channel
  if (channel === 'SECT' && !chat.sectId) {
    if (chat.connected && !chat.checkingSect) void chat.refreshSect()
    return
  }
  if (!chat.channels[channel].loaded) void chat.loadHistory(channel)
}
watch(() => chat.selected, async () => {
  virtualizer.value.measure()
  atBottom.value = true
  await bottom()
})
watch(() => rows.value.at(-1)?.id, (id, previous) => {
  if (id == null || id === previous) return
  if (atBottom.value || previous == null) void bottom()
  else unread.value++
})
watch(() => props.open, async open => {
  if (!open) return
  await nextTick()
  if (!props.open) return
  virtualizer.value.measure()
  await bottom()
  if (props.open) input.value?.focus({ preventScroll: true })
})
async function older() {
  const channel = chat.selected
  const first = virtualizer.value.getVirtualItems()[0]
  const anchor = first ? rows.value[first.index]?.id : undefined
  const offset = first ? (scroll.value?.scrollTop ?? 0) - first.start : 0
  await chat.loadHistory(channel, 'older')
  if (chat.selected !== channel || anchor == null) return
  await nextTick()
  const index = rows.value.findIndex(message => message.id === anchor)
  if (index >= 0) {
    virtualizer.value.scrollToIndex(index, { align: 'start' })
    if (scroll.value) scroll.value.scrollTop += offset
  }
}
function clipInput() {
  if (composing.value) return
  const clipped = Array.from(draft.value).slice(0, 500).join('')
  if (clipped !== draft.value) { draft.value = clipped; if (input.value) input.value.value = clipped }
}
function compositionEnd() { composing.value = false; clipInput() }
function send() {
  if (!canSend.value || !chat.send(draft.value)) return
  draft.value = ''
  void bottom()
  input.value?.focus()
}
function keydown(event: KeyboardEvent) {
  if (event.key !== 'Enter' || event.shiftKey || event.isComposing || composing.value || event.keyCode === 229) return
  event.preventDefault()
  if (!event.repeat) send()
}
function time(value: string) {
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '' : date.toLocaleTimeString('zh-CN', { hour12: false, hour: '2-digit', minute: '2-digit' })
}
</script>

<template>
  <PixelPanel class="chat-panel chat-room" aria-label="传音聊天室">
    <div class="room-heading"><strong>山海传音</strong><button class="chat-close text-button" aria-label="关闭传音" @click="emit('close')">✕</button></div>
    <div class="room-tabs" role="tablist" aria-label="传音频道">
      <button id="chat-world-tab" role="tab" :aria-selected="chat.selected === 'WORLD'" aria-controls="chat-world-panel" :class="{ selected: chat.selected === 'WORLD' }" @click="choose('WORLD')">世界</button>
      <button id="chat-system-tab" role="tab" :aria-selected="chat.selected === 'SYSTEM'" aria-controls="chat-system-panel" :class="{ selected: chat.selected === 'SYSTEM' }" @click="choose('SYSTEM')">系统</button>
      <button id="chat-sect-tab" role="tab" :aria-selected="inSectTab" aria-controls="chat-sect-panel" :class="{ selected: inSectTab }" @click="choose('SECT')">宗门</button>
      <button id="chat-team-tab" role="tab" :aria-selected="chat.selected === 'TEAM'" aria-controls="chat-team-panel" :class="{ selected: chat.selected === 'TEAM' }" @click="choose('TEAM')"><span v-if="chat.teamId" style="color:#97efaa">● </span>队伍</button>
    </div>
    <div class="room-status" role="status"><span class="status-dot" :class="{ disconnected: !chat.connected }"></span>{{ connectionLabel }}<span v-if="inSectTab && chat.sectName" class="room-sect-name" :title="chat.sectName">{{ chat.sectName }}</span></div>
    <button v-if="chat.latestBroadcast && chat.selected === 'WORLD'" class="room-broadcast" @click="choose('SYSTEM')"><b>山门告示</b> {{ chat.latestBroadcast.content }}</button>
    <div :id="`chat-${chat.selected.toLowerCase()}-panel`" class="room-channel" role="tabpanel" :aria-labelledby="`chat-${chat.selected.toLowerCase()}-tab`">
      <div v-if="state.error" class="room-error" role="alert"><span>{{ state.error }}</span><button :disabled="!!state.loading" @click="chat.retryHistory(chat.selected)">重试</button></div>
      <div class="room-history">
        <span v-if="state.loading">{{ state.loading === 'older' ? '正在翻阅旧笺…' : '正在接引传音…' }}</span>
        <span v-else-if="rows.length >= 200">已保留最近 200 条</span>
        <button v-else-if="state.loaded && state.hasOlder" @click="older">翻阅更早传音</button>
        <span v-else-if="state.loaded">— 传音卷首 —</span>
      </div>
      <div ref="scroll" class="room-scroll" :aria-busy="!!state.loading" tabindex="0" aria-label="传音消息列表" @scroll.passive="onScroll">
        <div v-if="chat.selected === 'TEAM' && !chat.teamId" class="room-empty">加入或创建秘境队伍后，可与队友实时传音商议战术<br /><RouterLink to="/secret" @click="emit('close')">前往秘境组队 →</RouterLink></div>
        <div v-else-if="!rows.length && !state.loading && !state.error" class="room-empty"><span>道</span>{{ emptyLabel }}</div>
        <div class="room-virtual" :style="{ height: totalHeight + 'px' }">
          <article v-for="row in virtualRows" :key="String(row.key)" :ref="measure" :data-index="row.index" class="room-message" :class="{ system: rows[row.index].channel === 'SYSTEM' || rows[row.index].senderId === null }" :style="{ transform: 'translateY(' + row.start + 'px)' }">
            <div class="message-meta"><strong>{{ rows[row.index].channel === 'SYSTEM' ? '[山门告示]' : rows[row.index].senderName }}</strong><time :datetime="rows[row.index].createdAt">{{ time(rows[row.index].createdAt) }}</time></div>
            <p>{{ rows[row.index].content }}</p>
          </article>
        </div>
      </div>
      <button v-if="unread" class="room-new" @click="bottom">{{ unread }} 条新传音 ↓</button>
    </div>
    <form class="room-compose" @submit.prevent="send">
      <label class="sr-only" :for="`${chat.selected.toLowerCase()}-chat-input`">{{ chat.selected === 'TEAM' ? '队伍' : inSectTab ? '宗门' : chat.selected === 'WORLD' ? '世界' : '系统' }}传音内容</label>
      <textarea :key="chat.selected" :id="`${chat.selected.toLowerCase()}-chat-input`" ref="input" v-model="draft" rows="2" :disabled="!writable" :placeholder="placeholder" @input="clipInput" @compositionstart="composing = true" @compositionend="compositionEnd" @keydown="keydown"></textarea>
      <div class="compose-footer"><small>{{ length }}/500 字</small><button class="pixel-button" type="submit" :disabled="!canSend">{{ cooldown ? (cooldown / 1000).toFixed(1) + 's' : '发送' }}</button></div>
    </form>
    <p v-if="mutedSeconds && chat.selected !== 'SYSTEM'" class="room-error send-feedback" role="status">已被山门禁言，剩余 {{ mutedSeconds }} 秒后解禁。</p>
    <p v-else-if="chat.sendError" class="room-error send-feedback" role="alert">{{ chat.sendError }}</p>
    <p v-else-if="chat.delivery" class="room-delivery" role="status">{{ chat.delivery }}</p>
    <button class="room-online" @click="onlineOpen = true; chat.loadOnline()"><span class="status-dot" :class="{ disconnected: !chat.connected }"></span>在线道友 <strong>{{ chat.online.count }}</strong><span>查看名册 ›</span></button>
  </PixelPanel>
  <PixelModal v-if="onlineOpen" title="山海同修" dismissible @close="onlineOpen = false">
    <div class="online-heading"><span>在线 {{ chat.online.count }} 位道友</span><button class="text-button" :disabled="chat.onlineLoading" @click="chat.loadOnline()">{{ chat.onlineLoading ? '正在寻访…' : '刷新' }}</button></div>
    <div v-if="chat.onlineError" class="room-error" role="alert"><span>{{ chat.onlineError }}</span><button @click="chat.loadOnline()">重试</button></div>
    <div class="online-list" :aria-busy="chat.onlineLoading">
      <div class="online-labels"><span>道号</span><span>境界</span><span>所在地区</span></div>
      <article v-for="player in players" :key="player.playerId" class="online-player"><div><img :src="player.avatar" alt="" loading="lazy" /><strong>{{ player.daoName }}</strong></div><span>{{ player.realmName }}</span><span>{{ player.regionName }}</span></article>
      <p v-if="!players.length && !chat.onlineLoading">暂无在线道友</p>
    </div>
  </PixelModal>
</template>

<style scoped>
.room-sect-name { min-width:0; flex:1; text-align:right; text-overflow:ellipsis; overflow:hidden; white-space:nowrap; color:#e4c887 }
.room-scroll .room-empty { min-height:0; padding:0 8px; line-height:1.7; text-align:center; gap:4px }
.room-scroll .room-empty>span { font-size:clamp(22px,4vh,46px); line-height:1.1 }
.chat-room { display:flex; flex-direction:column; min-height:0; overflow:auto; padding:14px 16px; gap:6px }
.room-heading { display:flex; align-items:center; justify-content:space-between; color:#ead39e; letter-spacing:2px; font-size:13px }
.room-tabs { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:3px; border-bottom:1px solid var(--gold-line); padding-bottom:6px }
.room-tabs button { padding:7px 2px; border:1px solid transparent; background:transparent; color:var(--text-secondary); font-size:12px }
.room-tabs .selected,.room-compose textarea,.room-new { background:rgba(14,19,22,.85); border:1px solid var(--gold-line) }
.room-tabs .selected { color:#f3dca4 }
.room-tabs button:disabled { opacity:.45 }
.room-tabs small { display:block; font-size:8px; margin-top:2px }
.room-status { display:flex; align-items:center; gap:7px; font-size:10px; color:var(--text-secondary) }
.disconnected { background:#ad8b62; box-shadow:none }
.room-broadcast { padding:7px 8px; border:1px solid #a68a4c; background:#493a22; color:#ffe19a; font-size:11px; text-align:left; line-height:1.7; max-height:70px; overflow:auto; overflow-wrap:anywhere }
.room-channel { display:flex; flex-direction:column; flex:1 0 auto; position:relative }
.room-history { font-size:9px; text-align:center; color:var(--text-secondary); min-height:26px; padding:3px }
.room-history button { background:none; border:0; color:#e5ca8a; font-size:10px }
.room-scroll { min-height:220px; flex:1 1 auto; overflow:auto; overscroll-behavior:contain; overflow-anchor:none; scrollbar-gutter:stable; contain:strict }
.room-virtual { position:relative; width:100% }
.room-message { position:absolute; top:0; left:0; width:100%; padding:8px 5px 13px; border-bottom:1px solid #81997626; box-sizing:border-box }
.message-meta { display:flex; justify-content:space-between; gap:8px; align-items:baseline }
.message-meta strong { font-size:11px; color:var(--gold-bright); overflow-wrap:anywhere }
.message-meta time { font-size:9px; white-space:nowrap; color:var(--text-secondary) }
.room-message p { white-space:pre-wrap; overflow-wrap:anywhere; font-size:13px; line-height:1.65; color:var(--text-primary); margin:4px 0 0 }
.room-message.system { background:#c59b3a0c; border-color:#b1945940 }
.room-message.system p,.room-message.system strong { color:#f5d58b }
.room-empty { min-height:180px; display:flex; flex-direction:column; align-items:center; justify-content:center; gap:12px; color:#90a88c; font-size:11px; position:absolute; inset:0 }
.room-empty>span { font-size:56px; color:#7f9d713d }
.room-new { position:absolute; bottom:8px; left:50%; transform:translateX(-50%); white-space:nowrap; padding:7px 10px; color:#ffe4a0; font-size:11px }
.room-compose { border-top:1px solid var(--gold-line); padding-top:8px }
.room-compose textarea { display:block; resize:none; width:100%; min-height:44px; padding:3px 8px; font-size:12px; line-height:1.5; color:var(--text-primary); border-radius:0; box-sizing:border-box }
.room-compose textarea:disabled { opacity:.55 }
.compose-footer { display:flex; justify-content:space-between; align-items:center; gap:8px; margin-top:6px }
.compose-footer small { font-size:9px; color:#a0b497 }
.compose-footer button { min-height:31px; font-size:11px; padding:5px 16px }
.room-error { display:flex; justify-content:space-between; align-items:center; gap:8px; padding:7px; color:#ffceab; background:#59352b; font-size:11px; line-height:1.6; overflow-wrap:anywhere }
.room-error button { flex-shrink:0; color:inherit; border:1px solid #bd9066; background:#342820; padding:4px 7px; font-size:10px }
.send-feedback { margin:0 }
.room-delivery { font-size:9px; line-height:1.6; color:#c8b981; margin:0 }
.room-online { display:flex; gap:6px; align-items:center; border:0; border-top:1px solid var(--gold-line); background:none; padding:10px 2px 2px; color:var(--text-secondary); font-size:10px; text-align:left }
.room-online strong { color:#f3dca4 }
.room-online>span:last-child { margin-left:auto; font-size:9px; color:#bcaa7e; white-space:nowrap; flex-shrink:0 }
.sr-only { position:absolute; width:1px; height:1px; overflow:hidden; clip-path:inset(50%) }
.online-heading { display:flex; justify-content:space-between; gap:14px; align-items:center; font-size:12px; margin-bottom:13px; color:var(--gold-bright) }
.online-heading button { font-size:11px }
.online-list { max-height:55dvh; overflow:auto; min-width:min(420px,100%) }
.online-labels,.online-player { display:grid; grid-template-columns:minmax(0,1.2fr) minmax(0,1fr) minmax(0,1fr); align-items:center; gap:12px; padding:9px 0; border-bottom:1px solid #a3927060; font-size:11px; color:var(--text-primary) }
.online-labels { color:var(--gold-accent); font-size:10px }
.online-player>div { display:flex; gap:8px; align-items:center; min-width:0 }
.online-player img { width:28px; height:28px; object-fit:cover; border:1px solid #9a8558; background:#425a3e; flex-shrink:0; image-rendering:auto }
.online-player strong,.online-player>span { overflow-wrap:anywhere }
.online-player strong { font-size:12px }
.online-list>p { padding:20px 0; text-align:center; font-size:12px; color:var(--text-secondary) }
@media (max-width:640px) {
  .room-scroll { min-height:180px }
  .online-labels,.online-player { gap:7px; font-size:10px }
  .online-player strong { font-size:11px }
  .online-player img { width:22px; height:22px }
  .online-player>div { gap:5px }
}
/* Keep a readable message and the send controls together on short screens. */
@media (max-height:720px) {
  .chat-room { padding:8px 12px; gap:4px }
  .chat-close { padding-block:0 }
  .room-tabs { padding-bottom:3px }
  .room-tabs button { padding-block:3px }
  .room-broadcast { max-height:36px; padding:3px 6px }
  .room-history { min-height:20px; padding:1px }
  .room-compose { padding-top:4px }
  .compose-footer { margin-top:3px }
  .room-online { padding-top:4px }
}
@media (max-height:620px) {
  .chat-room { gap:2px; padding-block:5px }
  .room-broadcast { max-height:26px }
  .room-compose { display:grid; grid-template-columns:minmax(0,1fr) auto; gap:6px }
  .compose-footer { flex-direction:column; gap:0; margin:0 }
  .compose-footer button { padding:2px 10px; min-height:28px }
}
@media (max-height:560px) {
  .room-scroll { min-height:72px }
}
</style>
