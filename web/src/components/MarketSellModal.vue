<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import { useActiveBattle } from '../composables/useActiveBattle'
import { canList, useMarketPrices } from '../composables/useMarketPrices'
import { usePlayerAction } from '../composables/usePlayerAction'
import { rarityLabel, rarityStyle } from '../utils/rarity'
import { assetUrl } from '../utils/assets'
import PixelModal from './pixel/PixelModal.vue'
import EnhanceBadge from './EnhanceBadge.vue'
import Treasure from './social/Treasure.vue'
import { amount, type Row } from './social/panel'
import './social/panels.css'
import '../styles/collection.css'

const props = defineProps<{ initialItemId?: number }>()
const emit = defineEmits<{ close: []; listed: [] }>()
const data = useGameDataStore(), player = usePlayerStore()
const { inActiveBattle } = useActiveBattle()
const { busy, error, run } = usePlayerAction()
const { prices, pricing, reloadPrices } = useMarketPrices()
const limit = 99_999_999
const slotsUsed = ref<number>(), itemId = ref(props.initialItemId)
const search = ref(''), quantity = ref(1), manualPrice = ref<number | ''>()
const bag = computed(() => player.player?.items.filter(canList) ?? [])
const configs = computed(() => new Map(data.bundle?.items.map(item => [item.code, item])))
const visible = computed(() => bag.value.filter(item =>
  (configs.value.get(item.itemCode)?.name ?? item.itemCode).includes(search.value.trim())))
const chosen = computed(() => bag.value.find(item => item.id === itemId.value))
const quote = computed(() => prices.value.find(row => row.itemCode === chosen.value?.itemCode))
const locked = computed(() => inActiveBattle.value ? '请先结束战斗。' : player.player?.activeTribulation
  ? '请先完成渡劫。' : slotsUsed.value != null && slotsUsed.value >= 10 ? '摊位已满，最多同时寄售 10 笔物品。' : '')
const validQty = computed(() => Number.isInteger(quantity.value) && quantity.value > 0 && quantity.value <= (chosen.value?.quantity ?? 0))
const affixes = computed(() => chosen.value?.extraData?.affixes?.length ?? 0)
const level = computed(() => chosen.value?.extraData?.enhanceLevel ?? 0)
const unit = computed(() => {
  const standard = quote.value?.suggestedUnitPrice
  if (!standard || chosen.value?.category !== 'EQUIP') return standard
  return Math.round(standard * (10 + affixes.value) / 10) + 75 * level.value
})
const total = computed(() => validQty.value && unit.value ? unit.value * quantity.value : 0)
const price = computed<number | ''>({
  get: () => manualPrice.value ?? (total.value > 0 && total.value <= limit ? total.value : ''),
  set: value => { manualPrice.value = value },
})
const tax = computed(() => !price.value || price.value === 1 ? 0 : Math.max(1, Math.floor(price.value / 20)))
const validPrice = computed(() => typeof price.value === 'number' && Number.isInteger(price.value)
  && price.value >= 1 && price.value <= limit)
const canSubmit = computed(() => slotsUsed.value != null && !busy.value && !pricing.value && !locked.value
  && chosen.value && validQty.value && validPrice.value)

function applySuggestion() { manualPrice.value = undefined }
async function choose(id: number) {
  itemId.value = id
  quantity.value = 1
  error.value = ''
  applySuggestion()
  await reloadPrices()
}
function load() {
  return run(async () => {
    const [listings] = await Promise.all([
      api<Row<'Listing'>[]>('/market/my-listings'), player.refresh(),
      props.initialItemId != null && reloadPrices(),
    ])
    slotsUsed.value = listings.length
  })
}
onMounted(load)
function submit() {
  const item = chosen.value, priceStones = price.value
  if (!canSubmit.value || !item || !priceStones) return
  return run(async () => {
    await api('/market/listings', { itemId: item.id, quantity: quantity.value, priceStones })
    emit('listed')
  })
}
</script>

<template>
  <PixelModal title="我要寄售" :dismissible="!busy || slotsUsed == null" @close="emit('close')">
    <div class="wc-paper sell-panel">
      <template v-if="slotsUsed == null">
        <p v-if="busy" role="status">正在核对储物袋与摊位…</p>
        <button v-else type="button" class="sc-btn" @click="load">重新加载</button>
      </template>
      <p v-else-if="locked" role="alert" class="sc-empty">{{ locked }}</p>
      <template v-else-if="itemId == null">
        <div v-if="bag.length" class="sell-picker wc-collection">
          <div class="sc-row sc-between">
            <span>选择寄售物品 · {{ visible.length }} 项</span>
            <input v-model="search" type="search" placeholder="搜寻物品" aria-label="搜寻寄售物品" />
          </div>
          <div v-if="visible.length" class="sell-grid" role="group" aria-label="可寄售物品">
            <button v-for="item in visible" :key="item.id" type="button" class="wc-item-card"
              :style="rarityStyle(configs.get(item.itemCode))" @click="choose(item.id)"
              :title="`${configs.get(item.itemCode)?.name ?? item.itemCode} · #${item.id}`">
              <span class="wc-item-top">
                <span class="wc-rarity-tag">{{ rarityLabel(configs.get(item.itemCode)) }}</span>
                <span v-if="item.category === 'EQUIP'" class="item-id">#{{ item.id }}</span>
              </span>
              <span class="wc-item-icon">
                <img :src="assetUrl('icons/' + (configs.get(item.itemCode)?.icon ?? '储物袋.png'))" alt="" width="42" height="42" />
                <EnhanceBadge v-if="item.category === 'EQUIP'" :level="item.extraData?.enhanceLevel" />
                <b v-else>×{{ amount(item.quantity) }}</b>
              </span>
              <strong>{{ configs.get(item.itemCode)?.name ?? item.itemCode }}</strong>
            </button>
          </div>
          <p v-else class="sc-empty">未找到相符的物品。</p>
          <small>我的在售 {{ slotsUsed }}/10 · 已穿戴和待确认洗练的法器无法寄售。</small>
        </div>
        <p v-else class="sc-empty">储物袋暂无可寄售物品。请先卸下法器或确认洗练结果。</p>
      </template>
      <p v-else-if="!chosen" class="sc-empty" role="alert">此物品已不在储物袋中或暂不可寄售，请返回重新选择。</p>
      <form v-else @submit.prevent="submit">
        <Treasure :code="chosen.itemCode" :quantity="chosen.quantity" :extra="chosen.extraData" detail />
        <div class="sc-row sc-between">
          <small>物品 #{{ chosen.id }} · 我的在售 {{ slotsUsed }}/10</small>
          <button v-if="!initialItemId" class="text-button" type="button" :disabled="busy" @click="itemId = undefined; error = ''">重选物品</button>
        </div>
        <section class="sc-box market-quote" aria-live="polite">
          <div class="sc-row sc-between">
            <strong v-if="pricing">正在查询坊市行情…</strong>
            <strong v-else-if="quote && unit">建议单价 {{ amount(unit) }} 灵石</strong>
            <span v-else>行情暂不可用，可手动定价。</span>
            <button type="button" class="text-button" :disabled="busy || pricing" @click="reloadPrices">刷新行情</button>
          </div>
          <template v-if="quote && !pricing">
            <small>基准 {{ amount(quote.baseUnitPrice) }} 灵石 · 在售 {{ amount(quote.activeListings) }} 单 / {{ amount(quote.activeQuantity) }} 件</small>
            <small v-if="quote.discountPercent" class="supply">同物供应充足，建议价下调 {{ quote.discountPercent }}%</small>
            <small v-if="chosen.category === 'EQUIP' && (affixes || level)">已计入 {{ affixes }} 条词条和 +{{ level }} 淬炼加价</small>
          </template>
        </section>
        <div class="sell-inputs">
          <label>寄售数量
            <input v-model.number="quantity" type="number" inputmode="numeric" min="1" :max="chosen.quantity" required :disabled="busy || chosen.quantity === 1" />
          </label>
          <label>整单总价（灵石）
            <input v-model.number="price" type="number" inputmode="numeric" min="1" :max="limit" required :disabled="busy" placeholder="请输入总价" />
          </label>
        </div>
        <button v-if="total && total <= limit" type="button" class="text-button" :disabled="busy || pricing" @click="applySuggestion">采用建议总价 · {{ amount(total) }} 灵石</button>
        <small v-else-if="total > limit">建议总价超过上限，请拆单或手动填写总价。</small>
        <p v-if="validPrice && validQty && price" class="net">预计灵税 {{ amount(tax) }} 灵石 · <b>实得 {{ amount(price - tax) }} 灵石</b></p>
        <p v-else-if="!validQty" class="error-text">请填写 1 至 {{ amount(chosen.quantity) }} 之间的整数数量。</p>
        <p v-else-if="!pricing" class="error-text">整单总价须为 1 至 99,999,999 之间的整数。</p>
        <small>寄售 72 小时，成交收取 5% 灵税。回款和退件由山门飞书送达。</small>
        <div class="sc-row sc-end">
          <button class="sc-btn" type="button" :disabled="busy" @click="emit('close')">返回</button>
          <button class="sc-btn main" type="submit" :disabled="!canSubmit">{{ busy ? '正在上架…' : '确认上架' }}</button>
        </div>
      </form>
      <p v-if="error" role="alert" class="error-text">{{ error }}</p>
    </div>
  </PixelModal>
</template>

<style scoped>
.sell-picker input { width:min(150px,100%); margin:0; padding:6px 9px; min-height:36px }
.sell-grid { display:grid; grid-template-columns:repeat(auto-fill,minmax(82px,1fr)); gap:7px; max-height:52dvh; overflow:auto; padding:3px 0; margin:10px 0; overscroll-behavior:contain }
.sell-grid .wc-item-card { height:auto; min-height:102px; gap:6px; padding:6px 4px }
.sell-grid .wc-item-card .wc-item-icon { margin-top:14px }
.sell-grid .wc-item-icon b { font-size:11px; padding:0 2px }
.sell-grid .wc-item-card strong { font-size:12px; line-height:16px; white-space:normal; text-wrap:balance }
.sell-grid .wc-item-top { font-size:10px }
.sell-grid .item-id { white-space:nowrap; overflow:hidden; text-overflow:ellipsis; color:var(--text-secondary) }
.sell-grid .enhance-mark { top:auto; bottom:-2px }
.sell-panel :deep(.treasure .attribute) { color:#98d9bd }
.sell-panel small { display:block }
.market-quote strong,.net b { color:var(--gold-bright) }
.market-quote .supply { color:#9adbb9 }
.sell-inputs { display:grid; grid-template-columns:minmax(0,2fr) minmax(0,3fr); gap:10px }
.sell-inputs label { margin:0; font-size:13px }
.sell-panel .net { margin:8px 0 }
</style>
