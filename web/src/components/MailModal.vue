<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { assetUrl } from '../utils/assets'
import { api } from '../api'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import PixelModal from './pixel/PixelModal.vue'
import Treasure from './social/Treasure.vue'
import { amount, remaining, stamp, usePanel, type Row } from './social/panel'
import './social/panels.css'

type Counts = Pick<Row<'Inbox'>, 'unreadCount' | 'unclaimedCount'>
type Letter = Omit<Row<'Mail'>, 'attachments'> & {
  attachments: { spiritStones: number; items: Row<'StoredItem'>[] }
}
type Inbox = Omit<Row<'Inbox'>, 'mails'> & { mails: Letter[] }
const emit = defineEmits<{ close: []; counts: [value: Counts] }>()
const player = usePlayerStore(), data = useGameDataStore()
const config = (code: string) => data.bundle?.items.find(i => i.code === code)
const kinds = { SYSTEM: '系统', SECT_NOTICE: '宗门', MARKET_PROCEEDS: '坊市回款', MARKET_RETURN: '坊市退件' }
const inbox = ref<Inbox>(), selected = ref<Letter>(), page = ref(1), cleaning = ref(false)
const { act, busy, loading, refresh, now, error, notice } = usePanel(load, ['MAIL_NOTIFY'])
const pending = computed(() => busy.value || loading.value)
const pages = computed(() => inbox.value ? Math.max(1, Math.ceil(inbox.value.total / inbox.value.pageSize)) : 1)
const attached = (m: Letter) => m.attachments.spiritStones > 0 || m.attachments.items.length > 0
function counts({ unreadCount, unclaimedCount }: Counts) {
  if (inbox.value) Object.assign(inbox.value, { unreadCount, unclaimedCount })
  emit('counts', { unreadCount, unclaimedCount })
}
async function load(): Promise<void> {
  const result = await api<Inbox>(`/mails?page=${page.value}`)
  const last = Math.max(1, Math.ceil(result.total / result.pageSize))
  if (page.value > last) { page.value = last; return load() }
  inbox.value = result
  counts(result)
  if (selected.value) {
    const current = result.mails.find(m => m.id === selected.value?.id)
    if (current) selected.value = current
    else if (Date.parse(selected.value.expiresAt) <= now.value) selected.value = undefined
  }
}
const stack = ref<HTMLElement>()
const nextExpiry = computed(() => Math.min(...(inbox.value?.mails.map(m => Date.parse(m.expiresAt)) ?? [])))
watch(now, (time, before) => {
  if (before < nextExpiry.value && time >= nextExpiry.value) void refresh()
})
function go(n: number) {
  page.value = n
  if (stack.value) stack.value.scrollTop = 0
  selected.value = undefined
  void refresh()
}
function open(m: Letter) {
  selected.value = m
  notice.value = error.value = ''
  if (m.isRead) return
  void act(async () => {
    const result = await api<Row<'Result'>>(`/mails/${m.id}/read`, {})
    m.isRead = true
    counts(result)
  })
}
function collect(action: 'claim' | 'all' | 'cleanup') {
  void act(async () => {
    const result = action === 'cleanup' ? await api<Row<'Result'>>('/mails/cleanup', undefined, 'DELETE')
      : action === 'all' ? await api<Row<'Result'>>('/mails/claim-all', {})
      : await api<Row<'Result'>>(`/mails/${selected.value!.id}/claim`, {})
    counts(result)
    cleaning.value = false
    if (action === 'cleanup') selected.value = undefined
    else if (selected.value && attached(selected.value)) {
      selected.value.isRead = selected.value.isClaimed = true
    }
    notice.value = action === 'cleanup' ? `已清理 ${result.affected} 封飞书` : `已领取 ${result.affected} 封飞书的附件`
    if (action !== 'cleanup' && result.affected) await player.refresh()
    await load()
  })
}
</script>

<template>
  <PixelModal title="山门飞书" :dismissible="!busy" @close="emit('close')">
    <div class="wc-paper letters" :class="{ reading: selected }">
      <div class="sc-row sc-between summary">
        <span>未读 <b>{{ inbox?.unreadCount ?? '—' }}</b>　待领 <b>{{ inbox?.unclaimedCount ?? '—' }}</b></span>
        <button class="sc-btn" :disabled="pending" @click="refresh">{{ loading ? '收信中…' : '刷新' }}</button>
      </div>
      <div v-if="error || notice" role="status" :class="error ? 'error-text' : 'received'">{{ error || notice }}</div>
      <div class="desk">
        <div class="index">
          <div ref="stack" class="stack">
            <button v-for="m in inbox?.mails" :key="m.id" class="envelope" :class="{ unread: !m.isRead }"
              :aria-pressed="selected?.id === m.id" :disabled="pending" @click="open(m)">
              <span class="sc-row sc-between"><span>{{ m.isRead ? '已读' : '● 未读' }} · {{ kinds[m.mailType] }}</span>
                <span v-if="attached(m)">{{ m.isClaimed ? '已领' : '◆ 待领' }}</span>
              </span>
              <strong>{{ m.title }}</strong>
              <span v-if="attached(m)" class="previews">
                <img v-if="m.attachments.spiritStones" :src="assetUrl('icons/灵石.png')" alt="灵石" width="23" />
                <img v-for="(item,i) in m.attachments.items.slice(0, 3)" :key="i" :src="assetUrl('icons/' + (config(item.itemCode)?.icon ?? '储物袋.png'))" :alt="config(item.itemCode)?.name ?? item.itemCode" width="23" />
                <span v-if="m.attachments.items.length > 3">+{{ m.attachments.items.length - 3 }}</span>
              </span>
              <span>{{ remaining(m.expiresAt, now) }}{{ Date.parse(m.expiresAt) > now ? '后到期' : '' }}</span>
            </button>
            <div v-if="!inbox?.mails.length" class="sc-empty">{{ loading ? '飞书送达中…' : error ? '暂未取到信件' : '暂无飞书' }}</div>
          </div>
          <div v-if="pages > 1" class="sc-pages">
            <button class="sc-btn" :disabled="pending || page <= 1" @click="go(page - 1)">上页</button>
            {{ page }} / {{ pages }}
            <button class="sc-btn" :disabled="pending || page >= pages" @click="go(page + 1)">下页</button>
          </div>
        </div>
        <article :key="selected?.id" class="letter">
          <template v-if="selected">
            <button class="sc-btn return" @click="selected = undefined">‹ 返回信匣</button>
            <div class="date">{{ kinds[selected.mailType] }} · {{ stamp(selected.createdAt) }}</div>
            <h3>{{ selected.title }}</h3>
            <p class="body">{{ selected.content }}</p>
            <section v-if="attached(selected)" class="sc-box gifts">
              <b>随信附件</b>
              <div v-if="selected.attachments.spiritStones" class="sc-row">
                <img :src="assetUrl('icons/灵石.png')" alt="" width="32" />灵石 ×{{ amount(selected.attachments.spiritStones) }}
              </div>
              <Treasure v-for="(item, i) in selected.attachments.items" :key="i" :code="item.itemCode" :quantity="item.quantity" :extra="item.extraData" />
              <button class="sc-btn main" :disabled="pending || selected.isClaimed || Date.parse(selected.expiresAt) <= now" @click="collect('claim')">
                {{ selected.isClaimed ? '附件已领取' : '领取附件' }}
              </button>
            </section>
            <div class="date">有效期至 {{ stamp(selected.expiresAt) }} · {{ remaining(selected.expiresAt, now) }}</div>
          </template>
          <div v-else class="sc-empty"><img :src="assetUrl('icons/山门飞书.png')" width="72" alt="" />选择左侧飞书，展开阅读</div>
        </article>
      </div>
      <footer v-if="cleaning" class="sc-row sc-between">
        <span>清理全部已读且没有待领附件的飞书？</span>
        <div class="sc-row"><button class="sc-btn" :disabled="busy" @click="cleaning = false">保留</button>
          <button class="sc-btn danger" :disabled="pending" @click="collect('cleanup')">确认清理</button></div>
      </footer>
      <footer v-else class="sc-row sc-between">
        <button class="sc-btn" :disabled="pending || !inbox?.total" @click="cleaning = true">清理已读空信</button>
        <button class="sc-btn main" :disabled="pending || !inbox?.unclaimedCount" @click="collect('all')">一键领取</button>
      </footer>
    </div>
  </PixelModal>
</template>

<style scoped>
:global(.modal-wrap:has(.wc-paper.letters)) { max-width: 890px }
.summary { padding-block: 5px; color:var(--gold-bright) }
.received { color:#a1e4bf; padding: 5px 0 }
.desk { display: grid; grid-template-columns: 34% 1fr; border-block: 3px double #9d8154; margin: 10px 0 15px }
.index, .letter { height: clamp(240px, 52dvh, 520px); padding: 10px 0 }
.index { display: flex; flex-direction: column; border-right: 1px solid #ac9063; padding-right: 10px }
.stack, .letter { overflow: auto; overscroll-behavior: contain; scrollbar-width: thin }
.stack { flex: 1 }
.envelope { width: 100%; text-align: left; display: grid; gap: 3px; padding: 10px; background: transparent; border: 0; border-bottom: 1px solid #bda577; color:var(--text-secondary); font-size: 12px; overflow-wrap: anywhere }
.previews { display:flex; align-items:center; gap:4px; flex-wrap:wrap }
.envelope strong { color:var(--text-primary); font-size: 14px; font-weight: 400 }
.envelope.unread strong { font-weight: bold }
.unread { color:#ffb7a6 }
.envelope[aria-pressed=true] { background:#172127de; box-shadow: inset 2px 0 var(--gold-accent) }
.letters .envelope:focus-visible { outline-offset: -2px; outline-color: #306253 }
.letter { padding: 18px clamp(12px, 3vw, 30px); background: linear-gradient(90deg,#80531a10,transparent 12%) }
.letter h3 { margin: 8px 0 18px; font-size: 20px }
.letter .body { white-space: pre-wrap; line-height: 2; font-size: 15px; margin-bottom: 20px }
.letter .sc-empty img { display: block; margin: 26px auto 16px }
.date { font-size: 12px; color:var(--gold-bright) }
.gifts { display: grid; gap: 10px }
.return { display: none }
@media (max-width: 720px) {
  .desk { display: block }
  .reading .index, .letters:not(.reading) .letter { display: none }
  .index, .letter { border: 0; padding: 8px 1px; height: clamp(210px, 100dvh - 325px, 530px) }
  .return { display: block; margin-bottom: 10px }
  .letter { background: none }
}
</style>
