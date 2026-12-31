<script setup lang="ts">
import { assetUrl } from '../utils/assets'
import { computed, ref } from 'vue'
import type { ItemData } from '../types'
import { slotNames, statName, signed } from '../utils/gameplay'
import { RARITIES, rarityLabel, rarityStyle } from '../utils/rarity'
import PixelModal from './pixel/PixelModal.vue'

const props = defineProps<{ items: ItemData[] }>()
const categories: Record<string, string> = {
  ELIXIR: '丹药', EQUIP: '法器', BOOK: '功法书卷', MATERIAL: '材料', TOKEN: '信物',
}
const category = (item: ItemData) => item.learnsSkillCode ? 'BOOK' : item.category
const kind = ref(''), grade = ref(''), search = ref('')
const selected = ref<ItemData>()
const filtered = computed(() => {
  const q = search.value.trim().toLowerCase()
  return props.items.filter(item => (!kind.value || category(item) === kind.value)
    && (!grade.value || item.rarity === grade.value)
    && [item.name, item.code, item.description].some(text => text.toLowerCase().includes(q)))
})
</script>

<template>
  <div class="filters">
    <h2>大陆全物资 <small>{{ filtered.length }} / {{ items.length }} 种</small></h2>
    <input v-model="search" type="search" aria-label="搜索物资" placeholder="名称、编码或描述" />
    <select v-model="kind" aria-label="物资分类">
      <option value="">全部分类</option>
      <option v-for="(label, key) in categories" :key="key" :value="key">{{ label }}</option>
    </select>
    <select v-model="grade" aria-label="物资品阶">
      <option value="">全部品阶</option>
      <option v-for="(rank, key) in RARITIES" :key="key" :value="key">{{ rank.name }}</option>
    </select>
  </div>
  <p v-if="!filtered.length" class="empty">未找到匹配的物资，请调整筛选条件。</p>
  <ul class="catalog">
    <li v-for="item in filtered" :key="item.code">
      <button :style="rarityStyle(item)" @click="selected = item">
        <img :src="assetUrl('icons/' + item.icon)" alt="" width="46" height="46" loading="lazy" />
        <span><strong>{{ item.name }}</strong><small>{{ categories[category(item)] ?? item.category }} · {{ rarityLabel(item) }}</small></span>
        <span aria-hidden="true">›</span>
      </button>
    </li>
  </ul>
  <PixelModal v-if="selected" :title="selected.name" dismissible @close="selected = undefined">
    <div class="intro">
      <img :src="assetUrl('icons/' + selected.icon)" alt="" width="64" height="64" />
      <div>{{ categories[category(selected)] ?? selected.category }} · {{ rarityLabel(selected) }}
        <code>{{ selected.code }}</code>
      </div>
    </div>
    <p>{{ selected.description }}</p>
    <dl>
      <template v-if="selected.equipSlot"><dt>部位</dt><dd>{{ slotNames[selected.equipSlot] }}</dd></template>
      <template v-for="(value, key) in selected.baseStats" :key="key"><dt>{{ statName(key) }}</dt><dd>{{ signed(value ?? 0) }}</dd></template>
      <template v-if="selected.recycleStones"><dt>回收灵石</dt><dd>{{ selected.recycleStones }}</dd></template>
      <template v-if="selected.learnsSkillCode"><dt>功法编码</dt><dd>{{ selected.learnsSkillCode }}</dd></template>
      <template v-if="selected.requiredRealmOrder"><dt>境界顺序要求</dt><dd>第 {{ selected.requiredRealmOrder }} 阶起</dd></template>
      <template v-if="selected.combatUseLimit"><dt>每场限用</dt><dd>{{ selected.combatUseLimit }} 次</dd></template>
      <template v-if="selected.combatCooldown"><dt>冷却</dt><dd>{{ selected.combatCooldown }} 回合</dd></template>
    </dl>
    <details><summary>完整物资配置</summary><pre>{{ JSON.stringify(selected, null, 2) }}</pre></details>
  </PixelModal>
</template>

<style scoped>
.filters { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; margin-bottom: 24px; }
h2 { flex: 1; white-space: nowrap; padding-right: 12px; font-size: 20px; color: #f8dfae; letter-spacing: 2px; }
h2 small { color: #a6beb0; font-weight: normal; letter-spacing: 1px; }
.filters input { width: min(100%, 280px); }
select { color: #e8dcbb; background: #0d1c1b; border: 1px solid #64746a; padding: 11px; }
.catalog { display: grid; gap: 10px; grid-template-columns: repeat(auto-fill, minmax(min(100%, 236px), 1fr)); }
.catalog button { display: flex; align-items: center; gap: 12px; width: 100%; padding: 12px; text-align: left; border: 1px solid #40594c; background: #10241fe6; }
.catalog button:hover { border-color: var(--rarity-color); background: #234236; }
.catalog img { background: #091916; border: 1px solid var(--rarity-color); }
.catalog strong { color: var(--rarity-color); font-weight: normal; }
.catalog small { display: block; color: #bdd0c2; margin-top: 6px; }
.catalog span:last-child { margin-left: auto; color: #94a593; font-size: 18px; }
.intro { display: flex; align-items: center; gap: 18px; margin-bottom: 12px; }
.intro img { background: #24392f; padding: 4px; }
code { display: block; font-size: 12px; margin-top: 5px; overflow-wrap: anywhere; }
dl { display: grid; grid-template-columns: auto 1fr; gap: 8px 20px; margin: 16px 0; font-size: 13px; }
dd { overflow-wrap: anywhere; }
details { border-top: 1px solid #ad986e; padding-top: 12px; }
summary { cursor: pointer; }
pre { max-height: 30vh; overflow: auto; white-space: pre-wrap; overflow-wrap: anywhere; margin-top: 8px; font-size: 12px; }
.empty { padding: 46px 0; text-align: center; color: #afc8ba; }
@media (max-width: 760px) {
  .filters input { width: 100%; }
  select { flex: 1; min-width: 0; }
}
</style>
