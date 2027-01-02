<script setup lang="ts">
import { computed, defineAsyncComponent, ref, watch } from 'vue'
import { assetUrl } from '../utils/assets'
import { rarityCode, rarityLabel, rarityStyle } from '../utils/rarity'
import { api } from '../api'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelModal from './pixel/PixelModal.vue'
import Treasure from './social/Treasure.vue'
import { amount, remaining, stamp, usePanel, type Row } from './social/panel'
import './social/panels.css'

type Listing = Row<'Listing'>
type Page = Omit<Row<'Page'>, 'listings'> & { listings: Listing[] }
const MarketSellModal = defineAsyncComponent(() => import('./MarketSellModal.vue'))
const MarketPriceTable = defineAsyncComponent(() => import('./MarketPriceTable.vue'))
const tabs = ['坊市淘珍', '我的摊位', '交易记录']
const categories = { ALL: '全部', ELIXIR: '丹药', EQUIP: '装备', MATERIAL: '材料', TOKEN: '信物' }
const player = usePlayerStore(), data = useGameDataStore()
const tab = ref(0), keyword = ref(''), search = ref(''), category = ref('ALL'), sort = ref('LATEST'), page = ref(1)
const browse = ref<Page>(), mine = ref<Listing[]>([]), history = ref<Listing[]>([])
const dialog = ref<'list' | 'prices' | 'buy' | 'cancel'>(), target = ref<Listing>()
const { act, refresh, loading, busy, error, notice, now } = usePanel(load, ['MAIL_NOTIFY'])
const pending = computed(() => loading.value || busy.value)
const balance = computed(() => player.player?.spiritStones ?? 0)
const shelfSize = 8
const pages = computed(() => Math.max(1, Math.ceil((tab.value === 0 ? browse.value?.total ?? 0
  : tab.value === 1 ? mine.value.length : history.value.length) / shelfSize)))
const rows = computed(() => tab.value === 0 ? browse.value?.listings ?? [] : (tab.value === 1 ? mine.value : history.value).slice((page.value - 1) * shelfSize, page.value * shelfSize))
const owned = (row: Listing) => row.sellerId === player.player?.id
const expired = (row: Listing) => Date.parse(row.expiresAt) <= now.value
function grade(row: Listing) {
  const snapshot = row.itemSnapshot as { rarity?: string } | undefined
  return snapshot?.rarity ? snapshot : data.bundle?.items.find(item => item.code === row.itemCode)
}
// The server fixes its own page size. A shelf may straddle two adjacent API pages.
async function listings(): Promise<Page> {
  const query = new URLSearchParams({ category: category.value, keyword: search.value, sort: sort.value })
  const fetchPage = (index: number) => api<Page>(`/market/listings?${query}&page=${index}`)
  const offset = (page.value - 1) * shelfSize
  const index = browse.value ? Math.floor(offset / browse.value.pageSize) + 1 : 1
  const result = await fetchPage(index)
  const last = Math.max(1, Math.ceil(result.total / shelfSize))
  if (page.value > last) { page.value = last; return listings() }
  const start = offset % result.pageSize
  const shelf = result.listings.slice(start, start + shelfSize)
  if (shelf.length < shelfSize && offset + shelf.length < result.total) {
    shelf.push(...(await fetchPage(index + 1)).listings.slice(0, shelfSize - shelf.length))
  }
  return { ...result, listings: shelf }
}
async function load() {
  const [stall, book, trades] = await Promise.all([
    api<Listing[]>('/market/my-listings'), tab.value === 0 ? listings() : undefined,
    tab.value === 2 ? api<Listing[]>('/market/history') : undefined,
  ])
  mine.value = stall
  if (book) browse.value = book
  if (trades) history.value = trades
  page.value = Math.min(page.value, pages.value)
}
const toolbar = ref<HTMLElement>()
function navigate(index: number, n = page.value) {
  if (n !== page.value) toolbar.value?.scrollIntoView({ block: 'start' })
  tab.value = index
  page.value = n
  notice.value = ''
  void refresh()
}
function filter() { search.value = keyword.value.trim(); navigate(0, 1) }
watch(now, (time, before) => {
  if (tab.value === 0 && rows.value.some(i => before < Date.parse(i.expiresAt) && time >= Date.parse(i.expiresAt))) void refresh()
})
function close() {
  if (error.value) void refresh()
  dialog.value = undefined
  target.value = undefined
  error.value = ''
}
function open(row: Listing) {
  error.value = notice.value = ''
  target.value = row
  dialog.value = owned(row) ? 'cancel' : 'buy'
}
function sell() {
  error.value = notice.value = ''
  dialog.value = 'list'
}
async function listed() {
  dialog.value = undefined
  notice.value = '寄售成功，物品已由坊市托管。'
  const [, inventory] = await Promise.allSettled([refresh(), player.refresh()])
  if (inventory.status === 'rejected') notice.value = '寄售成功，储物袋尚未同步，请刷新角色。'
}
function trade() {
  void act(async () => {
    const action = dialog.value, row = target.value
    if (action === 'buy' && row) {
      await api<Listing>(`/market/listings/${row.id}/buy`, {})
      notice.value = '购买成功，物品已收入储物袋。'
    } else if (action === 'cancel' && row) {
      await api<Listing>(`/market/listings/${row.id}/cancel`, {})
      notice.value = '已下架，请前往山门飞书领取退件。'
    } else return
    close()
    await Promise.all([load(), action !== 'cancel' && player.refresh()])
  })
}
</script>

<template>
  <PixelPanel class="wc-social bazaar">
    <header class="sc-hero">
      <div class="sc-hero-copy"><div class="sc-row sc-gold"><img :src="assetUrl('icons/hud-scales.svg')" alt="" width="24" />我的在售 {{ mine.length }}/10</div>
        <h2>山海坊市</h2>
      </div>
      <div class="sc-hero-actions">
        <div class="sc-row purse"><img :src="assetUrl('icons/hud-spirit-stone.svg')" alt="" width="22" />灵石 <b>{{ amount(balance) }}</b></div>
        <button class="sc-btn" :disabled="busy" @click="dialog = 'prices'">价格参考表</button>
        <button class="sc-btn gold" :disabled="pending || mine.length >= 10" @click="sell">{{ mine.length >= 10 ? '摊位已满' : '我要寄售' }}</button>
      </div>
    </header>
    <div ref="toolbar" class="sc-tabs">
      <button v-for="(title, index) in tabs" :key="title" class="sc-btn" :aria-pressed="index === tab" :disabled="pending" @click="navigate(index, 1)">{{ title }}</button>
    </div>
    <form v-if="tab === 0" class="filters" @submit.prevent="filter">
      <select v-model="category" aria-label="物品分类" :disabled="pending" @change="filter">
        <option v-for="(title, value) in categories" :key="value" :value="value">{{ title }}</option>
      </select>
      <select v-model="sort" aria-label="排序" :disabled="pending" @change="filter">
        <option value="LATEST">最新上架</option><option value="PRICE_ASC">价格从低到高</option><option value="PRICE_DESC">价格从高到低</option>
      </select>
      <div class="query"><input v-model="keyword" type="search" aria-label="物品名" maxlength="80" placeholder="搜索物品名" />
        <button class="sc-btn main" :disabled="pending">搜索</button></div>
    </form>
    <div class="sc-row sc-between toolbar">
      <span v-if="tab === 0" class="sc-muted">共 {{ browse?.total ?? '—' }} 笔 · 标价为整单总价</span>
      <span v-else-if="tab === 1" class="sc-muted">寄售 72 小时 · 回款与退件由飞书送达</span>
      <span v-else class="sc-muted">最近 30 笔成交 · 售出金额已扣灵税</span>
      <div class="sc-row">
        <button class="sc-btn" :disabled="pending" @click="refresh">{{ loading ? '更新中…' : '刷新' }}</button>
      </div>
    </div>
    <div v-if="notice" class="sc-feedback" role="status">{{ notice }}</div>
    <div v-if="error && !dialog" class="sc-feedback fail" role="alert">{{ error }}</div>
    <div v-if="rows.length" class="sc-grid">
      <article v-for="row in rows" :key="row.id" class="sc-card lot" :style="rarityStyle(grade(row))" :class="`rarity-${rarityCode(grade(row))}`">
        <div class="lot-main"><Treasure :code="row.itemCode" :quantity="row.quantity" :snapshot="row.itemSnapshot" /><span class="rarity-tag">{{ rarityLabel(grade(row)) }}</span></div>
        <template v-if="tab === 2">
          <div class="lot-meta sc-muted">{{ stamp(row.soldAt) }} · {{ owned(row) ? '买家 ' + (row.buyerName || '佚名') : '卖家 ' + row.sellerName }}</div>
          <div class="lot-side"><b class="sc-gold">{{ owned(row) ? '售出 +' + amount(row.priceStones - row.taxStones) : '买入 −' + amount(row.priceStones) }} 灵石</b><span v-if="owned(row)" class="sc-muted">灵税 {{ amount(row.taxStones) }}</span></div>
        </template>
        <template v-else>
          <div class="lot-meta sc-muted">{{ owned(row) ? '我的寄售' : row.sellerName }} · {{ expired(row) ? '已到期，等待退件' : '余 ' + remaining(row.expiresAt, now) }}</div>
          <div class="lot-side"><b class="sc-gold">{{ amount(row.priceStones) }} 灵石</b><button class="sc-btn" :class="{ main: !owned(row) }" :disabled="pending || expired(row)" @click="open(row)">{{ owned(row) ? '下架' : '购买' }}</button></div>
        </template>
      </article>
    </div>
    <p v-else-if="!loading && !error" class="sc-empty sc-muted">{{ ['暂无符合条件的珍宝', '摊位空闲，点击「我要寄售」选择物品', '暂无买卖记录'][tab] }}</p>
    <div v-if="pages > 1" class="sc-pages">
      <button class="sc-btn" :disabled="pending || page <= 1" @click="navigate(tab, page - 1)">上一页</button>
      {{ page }} / {{ pages }}
      <button class="sc-btn" :disabled="pending || page >= pages" @click="navigate(tab, page + 1)">下一页</button>
    </div>
    <p class="tax-line">寄售时限 72 小时 · 成交收取 5% 灵税 · 货款与退件由山门飞书送达</p>
  </PixelPanel>

  <MarketSellModal v-if="dialog === 'list'" @close="close" @listed="listed" />
  <MarketPriceTable v-else-if="dialog === 'prices'" @close="close" />
  <PixelModal v-else-if="dialog" :title="dialog === 'buy' ? '确认购买' : '确认下架'" :dismissible="!busy" @close="close">
    <form class="wc-paper" @submit.prevent="trade">
      <template v-if="target">
        <div class="sc-box"><Treasure :code="target.itemCode" :quantity="target.quantity" :snapshot="target.itemSnapshot" detail /></div>
        <template v-if="dialog === 'buy'">
          <p>卖家：{{ target.sellerName }} · 整单扣款 <b>{{ amount(target.priceStones) }} 灵石</b></p>
          <p v-if="balance >= target.priceStones">余额 {{ amount(balance) }} → {{ amount(balance - target.priceStones) }} 灵石</p>
          <p v-else class="error-text">还差 {{ amount(target.priceStones - balance) }} 灵石</p>
        </template>
        <p v-else>下架后，原物品将通过山门飞书退回，需手动领取。</p>
        <p v-if="expired(target)" class="error-text">此寄售已到期。</p>
      </template>
      <p v-if="error" role="alert" class="error-text">{{ error }}</p>
      <div class="sc-row sc-end">
        <button class="sc-btn" type="button" :disabled="busy" @click="close">返回</button>
        <button v-if="target" class="sc-btn main" :disabled="pending || expired(target) || (dialog === 'buy' && balance < target.priceStones)">{{ dialog === 'buy' ? '确认购买' : '确认下架' }}</button>
      </div>
    </form>
  </PixelModal>
</template>

<style scoped>
.sc-hero-copy { min-width:0 }
.sc-hero-actions { display:flex; align-items:center; gap:8px; flex-wrap:wrap; justify-content:flex-end }
.purse { background:#0d211dce; padding:5px 8px; border:1px solid #ac8a50; color:#ffdf9a }
.filters { display:grid; grid-template-columns:auto auto minmax(0,1fr); gap:8px }
.query { display:grid; grid-template-columns:1fr auto; gap:6px }
.toolbar { margin-top:12px }
.lot { display:grid; grid-template-columns:minmax(0,1fr) auto; grid-template-rows:auto auto; align-items:center; gap:4px 6px; height:96px; padding:7px }
.lot-main { display:flex; align-items:center; gap:4px; min-width:0; grid-column:1; grid-row:1 }
.lot-main .rarity-tag { display:none }
.lot-main :deep(.treasure) { min-width:0 }
.lot-main :deep(.treasure img) { border-color:var(--rarity-color,#a38753) }
.rarity-tag { flex:none; padding:2px 5px; border:1px solid var(--rarity-color,#9ea89e); color:var(--rarity-color,#d8d0b5); font-size:10px; line-height:1.4 }
.lot-meta { min-width:0; font-size:10px; line-height:1.3; grid-column:1; grid-row:2; overflow:hidden; text-overflow:ellipsis; white-space:nowrap }
.lot-side { display:flex; align-items:flex-end; flex-direction:column; gap:5px; min-width:64px; text-align:right; grid-column:2; grid-row:1 / 3 }
.lot-side b { white-space:nowrap; font-size:13px }
.lot-side .sc-btn { min-height:32px; padding:5px 9px; white-space:nowrap }
@container social (max-width: 525px) {
  .filters { grid-template-columns: 2fr 3fr }
  .query { grid-column:1/-1 }
  .lot { grid-template-columns:minmax(0,1fr) auto; gap:4px 9px }
  .lot-main { grid-column:1 }
  .lot-meta { grid-column:1; grid-row:2 }
  .lot-side { grid-column:2; grid-row:1 / 3 }
}
</style>
