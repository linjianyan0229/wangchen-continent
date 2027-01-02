<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useMarketPrices } from '../composables/useMarketPrices'
import { useGameDataStore } from '../stores/game'
import { assetUrl } from '../utils/assets'
import { rarityStyle } from '../utils/rarity'
import PixelModal from './pixel/PixelModal.vue'
import { amount } from './social/panel'
import './social/panels.css'

const emit = defineEmits<{ close: [] }>()
const data = useGameDataStore()
const { prices, pricing, priceError, reloadPrices } = useMarketPrices()
const search = ref('')
const configs = computed(() => new Map(data.bundle?.items.map(item => [item.code, item])))
const visible = computed(() => prices.value.filter(row =>
  (configs.value.get(row.itemCode)?.name ?? row.itemCode).includes(search.value.trim())))
onMounted(reloadPrices)
</script>

<template>
  <PixelModal title="价格参考表" dismissible @close="emit('close')">
    <div class="wc-paper price-book">
      <div class="price-tools">
        <input v-model="search" type="search" aria-label="搜索参考价" placeholder="搜索物品名" />
        <button type="button" class="sc-btn" :disabled="pricing" @click="reloadPrices">
          {{ pricing ? '更新中…' : priceError ? '重试' : '刷新行情' }}
        </button>
      </div>
      <p v-if="priceError" class="error-text" role="alert">暂未取得全服行情，请稍后重试。</p>
      <template v-else>
        <small role="status">全服在售 · {{ visible.length }} 种物品 · 单价以灵石计</small>
        <div v-if="visible.length" class="price-scroll" tabindex="0" aria-label="全服物品行情">
          <table>
            <thead><tr><th>物品</th><th>基准价</th><th>单 / 件</th><th>建议价</th></tr></thead>
            <tbody>
              <tr v-for="row in visible" :key="row.itemCode">
                <th scope="row">
                  <span class="price-item" :style="rarityStyle(configs.get(row.itemCode))">
                    <img :src="assetUrl('icons/' + (configs.get(row.itemCode)?.icon ?? '储物袋.png'))"
                      width="28" height="28" alt="" loading="lazy" />
                    {{ configs.get(row.itemCode)?.name ?? row.itemCode }}
                  </span>
                </th>
                <td>{{ amount(row.baseUnitPrice) }}</td>
                <td>{{ amount(row.activeListings) }} / {{ amount(row.activeQuantity) }}</td>
                <td><b>{{ amount(row.suggestedUnitPrice) }}</b>
                  <small v-if="row.discountPercent">−{{ row.discountPercent }}%</small>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
        <p v-else-if="!pricing" class="sc-empty">未找到相符的物品。</p>
      </template>
      <details>
        <summary>建议价如何计算？</summary>
        <small>同一物品在售达到 4 / 7 / 10 单或 20 / 40 / 60 件，建议价分别下调 10% / 20% / 30%，取较高降幅。</small>
        <small>表中法器按无词条、未淬炼计算。寄售时每条词条加 10%，每级淬炼再加 75 灵石。可自行定价，行情变化不影响已上架的价格。</small>
      </details>
    </div>
  </PixelModal>
</template>

<style scoped>
.price-tools { display:grid; grid-template-columns:1fr auto; gap:8px; align-items:center; margin-bottom:6px }
.price-tools input { margin:0 }
.price-scroll { max-height:50dvh; overflow:auto; overscroll-behavior:contain; margin:6px 0 10px; border:1px solid var(--gold-line) }
table { width:100%; border-collapse:separate; border-spacing:0; font-size:13px; font-variant-numeric:tabular-nums }
th,td { padding:6px; text-align:right; border-bottom:1px solid var(--gold-line); line-height:1.4 }
th:first-child { text-align:left }
thead th { position:sticky; top:0; color:var(--gold-bright); background:#212b2c; white-space:nowrap }
.price-item { display:flex; gap:6px; align-items:center; color:color-mix(in srgb,var(--rarity-color) 85%,white) }
.price-item img { flex:none; object-fit:contain }
td b,summary { color:var(--gold-bright) }
td small { display:block; color:#9adbb9 }
summary { cursor:pointer }
details small { display:block; margin-top:4px }
@media (max-width:480px) {
  table { font-size:12px }
  th,td { padding:6px 3px }
  .price-item { gap:3px }
  .price-item img { width:21px; height:21px }
}
</style>
