<script setup lang="ts">
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { assetUrl, vfxAsset } from '../utils/assets'
import { preloadAsset } from '../utils/assetFallback'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { useActiveBattle } from '../composables/useActiveBattle'
import { usePlayerAction } from '../composables/usePlayerAction'
import { canList } from '../composables/useMarketPrices'
import { usePillDetails } from '../composables/useBreakthroughPreview'
import { usePreferences } from '../composables/usePreferences'
import EnhanceBadge from './EnhanceBadge.vue'
import EquipmentSetProgress from './EquipmentSetProgress.vue'
import { enhanceBonus, equipmentStat, signed, statLabels, statName } from '../utils/gameplay'
import { RARITIES, rarityCode, rarityLabel, rarityStyle } from '../utils/rarity'
import type { ItemData, MessageResult, OwnedItem, Rarity } from '../types'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'
import PillEffectDetails from './PillEffectDetails.vue'
import '../styles/collection.css'

const MarketSellModal = defineAsyncComponent(() => import('./MarketSellModal.vue'))
const emit = defineEmits<{ forge: [itemId: number] }>()
const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, notice, run } = usePlayerAction()
const preferences = usePreferences()
const { inActiveBattle } = useActiveBattle()
const detailsOpen = ref(false)
const listingId = ref<number>()
const selectedId = ref<number | null>(null)
const filter = ref('ALL'), search = ref(''), needsRefresh = ref(false)
const recycleMode = ref(false), recycleIds = ref<number[]>([]), recycleOpen = ref(false)
const heading = ref<HTMLElement>()
const elixirVfx = ref(''), elixirFloatText = ref('')
let elixirTimer: ReturnType<typeof setTimeout> | undefined
const reduceMotion = computed(() => preferences.reduceMotion
  || (typeof window !== 'undefined' && window.matchMedia?.('(prefers-reduced-motion: reduce)').matches === true))
const route = useRoute()
onMounted(() => {
  const book = items.value.find(i => i.itemCode === route.query.book && config(i)?.learnsSkillCode && i.status === 'BAG')
  if (book) { selectItem(book); detailsOpen.value = true }
  for (const frame of ['vfx_elixir_great_heal', 'vfx_elixir_great_mana', 'vfx_elixir_stat_burst']) {
    void preloadAsset(vfxAsset(frame))
  }
})
onBeforeUnmount(() => { if (elixirTimer) clearTimeout(elixirTimer) })
const filters = [
  { code: 'ALL', name: '全部' }, { code: 'ELIXIR', name: '丹药' },
  { code: 'EQUIP', name: '法器' }, { code: 'BOOK', name: '书卷' },
  { code: 'MATERIAL', name: '材料' }, { code: 'TOKEN', name: '信物' },
]
const slots = [
  { code: 'WEAPON', name: '武器', mark: '剑' }, { code: 'ARMOR', name: '护甲', mark: '甲' },
  { code: 'ACCESSORY', name: '饰品', mark: '珏' }, { code: 'ARTIFACT', name: '法宝', mark: '印' },
]
const items = computed(() => (store.player?.items ?? []).filter(item => item.quantity > 0))
const equipped = computed(() => items.value.filter(item => item.status === 'EQUIPPED'))
const equipmentSlots = computed(() => slots.map(slot => ({ ...slot, item: equipped.value.find(item => itemSlot(item) === slot.code) })))
const visibleItems = computed(() => items.value.filter(item => matches(item, filter.value)
  && `${name(item)} ${config(item)?.description ?? ''} ${item.itemCode}`.toLocaleLowerCase().includes(search.value.trim().toLocaleLowerCase())))
watch([filter, search], () => { selectedId.value = null; detailsOpen.value = false })
const selected = computed(() => items.value.find(item => item.id === selectedId.value))
const selectedConfig = computed<(ItemData & { usableInBattle?: boolean }) | undefined>(() => selected.value ? config(selected.value) : undefined)
const { pill, failed: pillPreviewFailed } = usePillDetails(computed(() => selectedConfig.value?.breakthroughTier ? selectedConfig.value.code : undefined))
const setProgress = computed(() => (data.bundle?.sets ?? []).map(set => ({
  set,
  count: new Set(equipped.value.filter(item => config(item)?.setCode === set.code).map(itemSlot)).size,
})))
const wornSets = computed(() => setProgress.value.filter(entry => entry.count > 0))
const selectedSet = computed(() => setProgress.value.find(entry => entry.set.code === selectedConfig.value?.setCode))
const setMembers = computed(() => data.bundle?.items.filter(item => item.setCode === selectedSet.value?.set.code).map(item => item.name))
const currentEquipment = computed(() => {
  const item = selected.value
  return item?.category === 'EQUIP' ? equipped.value.find(entry => itemSlot(entry) === itemSlot(item)) : undefined
})
const comparisonComplete = computed(() => !!selectedConfig.value && !!selected.value?.extraData?.affixes
  && (!currentEquipment.value || (!!config(currentEquipment.value) && !!currentEquipment.value.extraData?.affixes)))
const comparison = computed(() => statLabels.map(stat => {
  const value = equipmentStat(selected.value, selectedConfig.value, stat.key)
  const current = currentEquipment.value && !config(currentEquipment.value) ? null
    : equipmentStat(currentEquipment.value, currentEquipment.value ? config(currentEquipment.value) : undefined, stat.key)
  return { ...stat, value, current, delta: comparisonComplete.value && current !== null ? value - current : null }
}))
const lockReason = computed(() => store.player?.activeTribulation ? '请先完成渡劫。' : inActiveBattle.value ? '请先结束战斗。' : '')
const actionLocked = computed(() => !!lockReason.value || busy.value || needsRefresh.value)
const recycleItems = computed(() => items.value.filter(item => recycleIds.value.includes(item.id)))
const recycleTotal = computed(() => recycleItems.value.reduce((sum, item) => sum + recycleValue(item), 0))
const recycledStones = computed(() => recycleItems.value.reduce((n, i) => n + (config(i)?.rarity === 'LEGENDARY' ? 2 : config(i)?.rarity === 'EPIC' ? 1 : 0), 0))
const recycleHasHighTier = computed(() => recycleItems.value.some(item => ['EPIC', 'LEGENDARY'].includes(rarityCode(config(item)))))

type RecycleResult = { recycledCount: number; spiritStonesGained: number; spiritStones: number; message: string }
type ItemUseResult = MessageResult & { useEffect?: { type?: string }; statChanges?: Record<string, number> }
function recyclable(item: OwnedItem) { return item.category === 'EQUIP' && item.status === 'BAG' && item.quantity === 1 && !item.extraData?.pendingAffixes }
function recycleValue(item: OwnedItem) {
  const source = config(item)
  const base = Number.isFinite(source?.recycleStones) ? Number(source?.recycleStones) : RARITIES[rarityCode(source)].stones
  const affixCount = item.extraData?.affixes?.length ?? 0
  return Math.floor(base * (10 + affixCount) / 10) + 30 * (item.extraData?.enhanceLevel ?? 0)
}
function isRecycleSelected(item: OwnedItem) { return recycleIds.value.includes(item.id) }
function toggleRecycleSelection(item: OwnedItem) {
  if (actionLocked.value || !recyclable(item)) return
  if (isRecycleSelected(item)) recycleIds.value = recycleIds.value.filter(id => id !== item.id)
  else if (recycleIds.value.length >= 50) error.value = '单次最多选择 50 件法器。'
  else recycleIds.value = [...recycleIds.value, item.id]
}
function quickSelect(code: Rarity | 'CLEAR') {
  if (code === 'CLEAR') { recycleIds.value = []; return }
  recycleIds.value = items.value.filter(item => recyclable(item) && rarityCode(config(item)) === code).slice(0, 50).map(item => item.id)
}
function toggleRecycleMode() {
  selectedId.value = null
  recycleMode.value = !recycleMode.value
  if (!recycleMode.value) recycleIds.value = []
}
function prepareRecycle(ids: number[]) {
  if (actionLocked.value) return
  if (ids.length > 50) { error.value = '单次最多回收 50 件法器。'; return }
  const valid = [...new Set(ids)].filter(id => {
    const item = items.value.find(entry => entry.id === id)
    return !!item && recyclable(item)
  })
  if (!valid.length) { error.value = '只有未穿戴的单件装备可以炼化回收。'; return }
  recycleIds.value = valid
  error.value = ''
  recycleOpen.value = true
}
function closeRecycle() {
  if (busy.value) return
  recycleOpen.value = false
  if (!recycleMode.value) recycleIds.value = []
  error.value = ''
}
async function recycle() {
  const ids = recycleItems.value.map(item => item.id)
  if (!ids.length || actionLocked.value) return
  if (ids.length !== recycleIds.value.length || !recycleItems.value.every(recyclable)) {
    error.value = '装备状态已变化，请返回重新选择。'
    return
  }
  await run(async () => {
    const result = await api<RecycleResult>('/v1/item/recycle', { itemIds: ids })
    notice.value = result.message || `已炼化回收 ${ids.length} 件法器，获得 ${result.spiritStonesGained} 灵石。`
    journal.log(notice.value)
    recycleOpen.value = false
    recycleMode.value = false
    recycleIds.value = []
    needsRefresh.value = true
    await refresh()
  })
}

function config(item: OwnedItem) { return data.bundle?.items.find(entry => entry.code === item.itemCode) }
function name(item: OwnedItem) { return (config(item)?.name ?? item.itemCode) + (item.extraData?.enhanceLevel ? ' +' + item.extraData.enhanceLevel : '') }
function itemSlot(item: OwnedItem) { return item.equipSlot ?? config(item)?.equipSlot ?? '' }
function slotName(item: OwnedItem) { return slots.find(slot => slot.code === itemSlot(item))?.name ?? '装备' }
function matches(item: OwnedItem, code: string) {
  if (code === 'ALL') return true
  if (code === 'BOOK') return !!config(item)?.learnsSkillCode
  if (code === 'MATERIAL') return item.category === code && !config(item)?.learnsSkillCode
  return item.category === code
}
function count(code: string) { return items.value.filter(item => matches(item, code)).length }
function category(item: OwnedItem) {
  return config(item)?.learnsSkillCode ? '功法书卷'
    : ({ ELIXIR: '丹药', EQUIP: '法器', MATERIAL: '材料', TOKEN: '信物' } as Record<string, string>)[item.category] ?? '物品'
}
function status(item: OwnedItem) { return item.status === 'EQUIPPED' ? '已穿戴' : item.status === 'BAG' ? '在储物袋中' : '暂不可操作' }
function realmName(order: number) { return data.bundle?.realms.find(realm => realm.order === order)?.name ?? `境界序位 ${order}` }
function useHint(item: OwnedItem, itemData: ItemData | undefined) {
  if (!itemData || !store.player) return '物品资料暂缺，请刷新后重试。'
  if (item.status !== 'BAG') return item.status === 'EQUIPPED' ? '此物已穿戴。' : '当前状态暂不可使用。'
  if (itemData.requiredRealmOrder && itemData.requiredRealmOrder > store.player.realmOrder) return `需达到${realmName(itemData.requiredRealmOrder)}方可使用。`
  if (itemData.learnsSkillCode) {
    if (store.player.skills.some(skill => skill.skillCode === itemData.learnsSkillCode)) return '已经领悟，无需重复研读。'
    const skill = data.bundle?.skills.find(skill => skill.code === itemData.learnsSkillCode)
    if (!skill) return '功法资料暂缺，请刷新后重试。'
    return store.player.realmOrder < skill.unlockRealmOrder ? `需达到${realmName(skill.unlockRealmOrder)}方可研读。` : ''
  }
  if (itemData.useEffect?.type === 'HEAL') return store.player.hp >= store.player.maxHp ? '气血已满，无需服用。' : ''
  if (itemData.useEffect?.type === 'RESTORE_MP') return store.player.mp >= store.player.maxMp ? '灵力已满，无需服用。' : ''
  if (itemData.useEffect?.type === 'DUAL_RECOVERY' && store.player.hp >= store.player.maxHp && store.player.mp >= store.player.maxMp) return '气血与灵力已满，无需服用丹药。'
  if (itemData.useEffect?.type === 'PERMANENT_STAT') {
    const limit = itemData.useEffect.maxUseCount ?? 10
    const used = store.player.elixirUsage?.[item.itemCode] ?? 0
    return used >= limit ? `此种丹药已服用 ${used} / ${limit} 颗，达到终生上限。` : ''
  }
  return ''
}
function equipHint(item: OwnedItem) {
  if (!config(item)) return '物品资料暂缺，请刷新后重试。'
  if (item.status === 'EQUIPPED') return ''
  const required = config(item)?.requiredRealmOrder
  if (required && required > (store.player?.realmOrder ?? 0)) return `需达到${realmName(required)}方可穿戴。`
  if (item.status !== 'BAG' || item.quantity !== 1 || !slots.some(slot => slot.code === itemSlot(item))) return '当前物品不能穿戴。'
  return ''
}
function usable(itemData: ItemData | undefined) {
  return !!itemData?.learnsSkillCode || ['HEAL', 'RESTORE_MP', 'DUAL_RECOVERY', 'PERMANENT_STAT', 'EXP_BUFF'].includes(itemData?.useEffect?.type ?? '')
}
function recovery(itemData: ItemData, hp = itemData.useEffect?.type === 'HEAL') {
  const player = store.player, effect = itemData.useEffect
  if (!player || !effect) return null
  const flat = effect.type === 'DUAL_RECOVERY' ? (hp ? effect.flatHp : effect.flatMp) : effect.flatAmount
  const maximum = hp ? player.maxHp : player.maxMp, current = hp ? player.hp : player.mp
  const base = (flat ?? 0) + maximum * (hp ? effect.maxHpRatio ?? 0 : effect.maxMpRatio ?? 0)
  return Math.max(0, Math.min(maximum - current, Math.floor(base * (hp && player.spiritRoot === 'WOOD' ? 1.1 : 1))))
}
function selectItem(item: OwnedItem) {
  if (busy.value) return
  if (recycleMode.value) { toggleRecycleSelection(item); return }
  detailsOpen.value = selectedId.value === item.id
  selectedId.value = item.id
  if (!detailsOpen.value) void nextTick(() => document.querySelector('.bag-inspector')?.scrollIntoView({ block: 'nearest' }))
  error.value = ''; notice.value = ''
}
function clearFilters() { filter.value = 'ALL'; search.value = '' }
function sell() {
  if (actionLocked.value || recycleMode.value || !selected.value || !canList(selected.value)) return
  listingId.value = selected.value.id
}
function listed() {
  listingId.value = undefined
  detailsOpen.value = false
  return run(async () => {
    notice.value = '寄售成功，物品已由坊市托管。'
    journal.log(notice.value)
    needsRefresh.value = true
    await refresh()
  })
}
async function refresh() {
  await store.refresh()
  needsRefresh.value = false
  if (selectedId.value !== null && !selected.value) {
    selectedId.value = null
    await nextTick()
    heading.value?.focus()
  }
}
async function act(action: 'use' | 'equip' | 'unequip') {
  const item = selected.value
  if (!item || actionLocked.value) return
  if (action === 'use' && (!usable(config(item)) || useHint(item, config(item)))) return
  if (action !== 'use' && (item.category !== 'EQUIP' || equipHint(item) || (action === 'unequip' ? item.status !== 'EQUIPPED' : item.status !== 'BAG'))) return
  await run(async () => {
    const result = await api<ItemUseResult>(`/item/${action}`, { itemId: item.id })
    notice.value = result.message; journal.log(result.message)
    if (action === 'use' && result.useEffect) {
      const effect = result.useEffect
      const frames: Record<string, string> = {
        HEAL: 'vfx_elixir_great_heal', RESTORE_MP: 'vfx_elixir_great_mana',
        DUAL_RECOVERY: 'vfx_elixir_great_heal', PERMANENT_STAT: 'vfx_elixir_stat_burst',
      }
      const labels: Record<string, string> = {
        maxHp: '永久气血上限', maxMp: '永久灵力上限', atk: '永久攻击', def: '永久防御', spd: '永久身法', hp: '气血', mp: '灵力',
      }
      const changes = result.statChanges ?? {}
      const text = Object.entries(changes).filter(([, value]) => Number(value) !== 0)
        .map(([key, value]) => `${labels[key] ?? key} ${signed(Number(value))}`).join(' · ')
      const frame = effect?.type ? frames[effect.type] : undefined
      if (frame && text) {
        if (elixirTimer) clearTimeout(elixirTimer)
        elixirVfx.value = frame
        elixirFloatText.value = text
        elixirTimer = setTimeout(() => { elixirVfx.value = ''; elixirFloatText.value = '' }, 1100)
      }
    }
    needsRefresh.value = true
    await refresh()
  })
}
</script>

<template>
  <PixelPanel class="collection-panel wc-collection wc-inventory" :aria-busy="busy">
    <header class="wc-heading">
      <div><span class="wc-kicker">储物袋 · 法器与珍藏</span><h2 ref="heading" tabindex="-1">袖里乾坤</h2></div>
      <div class="wc-heading-actions"><span class="wc-count">藏物 {{ items.length }} · 穿戴 {{ equipped.length }}/4</span><button type="button" class="wc-inline-button wc-recycle-toggle" :aria-pressed="recycleMode" :disabled="recycleMode ? busy : actionLocked" @click="toggleRecycleMode">{{ recycleMode ? '退出炼化' : '批量炼化' }}</button></div>
    </header>
    <p v-if="lockReason" class="wc-feedback">{{ lockReason }}结束后可使用、寄售物品或操作装备。</p>
    <fieldset v-if="recycleMode" class="wc-recycle-toolbar" :disabled="actionLocked" aria-label="批量回收筛选">
      <span>点击物品格选择未穿戴法器</span><button type="button" @click="quickSelect('COMMON')">选凡品</button><button type="button" @click="quickSelect('UNCOMMON')">选灵品</button><button type="button" @click="quickSelect('RARE')">选玄品</button><button type="button" @click="quickSelect('CLEAR')">清空</button><b>已选 {{ recycleItems.length }} 件 · {{ recycleTotal }} 灵石</b><button type="button" class="wc-recycle-confirm" :disabled="!recycleItems.length || busy" @click="prepareRecycle(recycleIds)">确认回收</button>
    </fieldset>
    <p v-if="notice" class="wc-feedback wc-success" role="status">{{ notice }}</p>
    <div v-if="error || (needsRefresh && !busy)" class="wc-feedback wc-error" role="alert"><span>{{ needsRefresh ? '操作已完成，角色资料未同步。请先刷新再继续。' : error }}</span><button type="button" :disabled="busy" @click="run(refresh)">{{ busy ? '正在同步…' : '刷新角色' }}</button></div>
    <div class="wc-inventory-layout">
      <aside class="wc-equipment" aria-labelledby="wc-equipment-title">
        <h3 id="wc-equipment-title" class="wc-visually-hidden">随身法器 · 四位护身</h3>
        <div class="wc-equipment-grid">
          <div v-for="slot in equipmentSlots" :key="slot.code" class="wc-equipment-slot" :class="{ 'wc-slot-filled': slot.item }"
            :style="slot.item && rarityStyle(config(slot.item))">
            <button v-if="slot.item" type="button" :disabled="recycleMode" :title="recycleMode ? '请先卸下装备' : undefined" :aria-label="`${slot.name}：${name(slot.item)}，查看属性或卸下`" @click="selectItem(slot.item)">
              <span class="wc-slot-label">{{ slot.name }}</span>
              <span class="wc-rarity-frame">
                <img :src="assetUrl('icons/' + (config(slot.item)?.icon ?? '储物袋.png'))" alt="" width="36" height="36" />
                <EnhanceBadge class="wc-slot-enhancement" :level="slot.item.extraData?.enhanceLevel" />
              </span>
              <strong>{{ name(slot.item) }}</strong><small>{{ rarityLabel(config(slot.item)) }}</small>
            </button>
            <div v-else class="wc-slot-empty"><span class="wc-slot-label">{{ slot.name }}</span><span class="wc-slot-mark" aria-hidden="true">{{ slot.mark }}</span><strong>未穿戴</strong><small>等待机缘</small></div>
          </div>
        </div>
        <section class="wc-player-stats" aria-labelledby="wc-stats-title"><h3 id="wc-stats-title">当前汇总属性</h3><dl><div v-for="stat in statLabels" :key="stat.key"><dt>{{ stat.key === 'spd' ? '身法' : stat.key === 'maxHp' ? '气血' : stat.key === 'maxMp' ? '灵力' : stat.label }}</dt><dd>{{ store.player?.[stat.key] ?? '—' }}</dd></div></dl></section>
        <EquipmentSetProgress v-for="entry in wornSets" :key="entry.set.code" v-bind="entry" />
      </aside>
      <section class="wc-bag-shelf" aria-labelledby="wc-bag-title">
        <div class="wc-section-heading"><h3 id="wc-bag-title">行囊藏物</h3><span>{{ recycleMode ? '选中后确认炼化' : '点击查看详情' }}</span></div>
        <div class="wc-tool-row"><div class="wc-filters" role="group" aria-label="物品分类"><button v-for="tab in filters" :key="tab.code" type="button" :aria-pressed="filter === tab.code" @click="filter = tab.code">{{ tab.name }}<span>{{ count(tab.code) }}</span></button></div><label class="wc-search"><span class="wc-visually-hidden">搜寻藏物</span><input v-model="search" type="search" placeholder="搜寻物品" autocomplete="off" /></label></div>
        <p class="wc-result-count" role="status">当前 {{ visibleItems.length }} 项<span>含已穿戴装备</span></p>
        <ul v-if="visibleItems.length" class="wc-item-grid">
          <li v-for="item in visibleItems" :key="item.id"><button type="button" class="wc-item-card" :disabled="recycleMode && (actionLocked || !recyclable(item))" :title="recycleMode && item.status === 'EQUIPPED' ? '请先卸下装备' : undefined" :class="{ 'wc-item-equipped': item.status === 'EQUIPPED', 'wc-item-selected': isRecycleSelected(item) || selectedId === item.id, 'wc-item-recyclable': recyclable(item) }" :style="rarityStyle(config(item))" :aria-pressed="recycleMode ? isRecycleSelected(item) : undefined" :aria-label="`${name(item)}，${rarityLabel(config(item))}，${category(item)}，数量${item.quantity}，${status(item)}${recycleMode ? '，' + (recyclable(item) ? '点击选择回收' : item.status === 'EQUIPPED' ? '请先卸下装备' : '不可回收') : '，查看详情'}`" @click="selectItem(item)">
            <span class="wc-item-top"><span class="wc-rarity-tag">{{ rarityLabel(config(item)) }}</span><span v-if="recycleMode" class="wc-select-mark">{{ isRecycleSelected(item) ? '✓' : recyclable(item) ? '○' : '—' }}</span><span v-else-if="item.status === 'EQUIPPED'" class="wc-equipped-badge">已穿戴</span></span>
            <span class="wc-item-icon"><img :src="assetUrl('icons/' + (config(item)?.icon ?? '储物袋.png'))" alt="" width="42" height="42" /><EnhanceBadge v-if="item.category === 'EQUIP'" :level="item.extraData?.enhanceLevel" /><b v-else>×{{ item.quantity }}</b></span>
            <strong>{{ recycleMode && item.status === 'EQUIPPED' ? '请先卸下装备' : name(item) }}</strong>
          </button></li>
          <li v-for="index in Math.max(0, 24 - visibleItems.length)" :key="'empty-' + index" aria-hidden="true" class="bag-space"></li>
        </ul>
        <div v-else class="wc-empty"><span aria-hidden="true">藏</span><h3>{{ items.length ? '未寻得相符藏物' : '行囊尚空' }}</h3><p>{{ items.length ? '试试其他分类，或更换搜寻文字。' : '前往山野历练，收集属于你的机缘。' }}</p><button v-if="filter !== 'ALL' || search" type="button" class="wc-inline-button" @click="clearFilters">查看全部藏物</button><RouterLink v-else to="/explore" class="wc-inline-link">前往历练 →</RouterLink></div>
        <footer v-if="selected && !recycleMode" class="bag-inspector" aria-live="polite">
          <div><strong :style="rarityStyle(selectedConfig)">{{ name(selected) }} ×{{ selected.quantity }} · {{ rarityLabel(selectedConfig) }}</strong><small>{{ selectedConfig?.description }}</small></div>
          <button class="pixel-button" @click="detailsOpen = true">详情</button>
          <template v-if="selected.category === 'EQUIP'">
            <button class="pixel-button button-gold" :disabled="actionLocked || !!equipHint(selected)"
              @click="act(selected.status === 'EQUIPPED' ? 'unequip' : 'equip')">{{ selected.status === 'EQUIPPED' ? '卸下' : '穿戴' }}</button>
            <button v-if="recyclable(selected)" class="pixel-button" :disabled="actionLocked" @click="prepareRecycle([selected.id])">炼化</button>
          </template>
          <button v-else-if="usable(selectedConfig)" class="pixel-button button-gold" :disabled="actionLocked || !!useHint(selected, selectedConfig)"
            @click="act('use')">{{ selectedConfig?.learnsSkillCode ? '研读' : '使用' }}</button>
          <button v-if="canList(selected)" type="button" class="pixel-button" :disabled="actionLocked" @click="sell">寄售</button>
          <small v-if="usable(selectedConfig) && useHint(selected, selectedConfig)">{{ useHint(selected, selectedConfig) }}</small>
        </footer>
      </section>
    </div>
  </PixelPanel>
  <Teleport to="body">
    <div v-if="elixirVfx && elixirFloatText" class="wc-elixir-feedback" :class="{ 'wc-elixir-reduced': reduceMotion }" role="status" aria-live="polite">
      <img :src="vfxAsset(elixirVfx)" alt="" />
      <strong>{{ elixirFloatText }}</strong>
    </div>
  </Teleport>
  <PixelModal v-if="detailsOpen && selected && listingId == null" :title="name(selected)" :dismissible="!busy" @close="detailsOpen = false">
    <div class="wc-item-detail" :aria-busy="busy">
      <div class="wc-detail-intro"><span class="wc-rarity-frame wc-detail-rarity" :style="rarityStyle(selectedConfig)"><img :src="assetUrl('icons/' + (selectedConfig?.icon ?? '储物袋.png'))" alt="" width="68" height="68" /></span><div><p>{{ selectedConfig?.description ?? '物品资料暂缺，请刷新后查看。' }}</p><p class="wc-detail-meta">{{ category(selected) }} · 持有 {{ selected.quantity }} 件 · {{ status(selected) }}</p><p class="wc-detail-meta">品阶：<b class="wc-rarity-tag" :style="rarityStyle(selectedConfig)">{{ rarityLabel(selectedConfig) }}</b></p></div></div>
      <button v-if="canList(selected)" type="button" class="wc-inline-button" :disabled="actionLocked" @click="sell">寄售</button>
      <PillEffectDetails v-if="pill" :pill="pill" />
      <p v-else-if="pillPreviewFailed" class="wc-detail-meta">暂未取得当前境界药效，以上为物品说明。</p>
      <template v-if="selected.category === 'EQUIP'">
        <p class="wc-detail-subtitle">{{ slotName(selected) }}位 · {{ currentEquipment ? `当前穿戴：${name(currentEquipment)}` : '当前空置' }}</p>
        <template v-if="selectedConfig">
          <p class="wc-detail-note">基础与淬炼　<span v-for="(base, key) in selectedConfig.baseStats" :key="key">{{ statName(key) }} {{ base }} + {{ enhanceBonus(base ?? 0, selected.extraData?.enhanceLevel) }}　</span></p>
          <table class="wc-compare"><caption>{{ selected.status === 'EQUIPPED' ? '当前装备属性（基础、淬炼与词条）' : '换装对比（基础、淬炼与词条）' }}</caption><thead><tr><th scope="col">属性</th><th scope="col">此件</th><th scope="col">在身</th><th scope="col">变化</th></tr></thead><tbody><tr v-for="stat in comparison" :key="stat.key"><th scope="row">{{ stat.key === 'spd' ? '速度' : stat.label }}</th><td>{{ stat.value }}</td><td>{{ stat.current ?? '未知' }}</td><td :class="{ 'wc-stat-gain': stat.delta !== null && stat.delta > 0, 'wc-stat-loss': stat.delta !== null && stat.delta < 0 }">{{ stat.delta === null ? '待确认' : signed(stat.delta) }}</td></tr></tbody></table>
          <p v-if="!comparisonComplete" class="wc-detail-note">词条或装备资料尚未完整记录，暂不推算换装变化；穿戴后以实际属性为准。</p>
          <p v-else-if="selected.status === 'BAG'" class="wc-detail-note">仅比较单件属性，未计入套装共鸣和灵根加成。替换后原装备回到储物袋。</p>
          <EquipmentSetProgress v-if="selectedSet" v-bind="selectedSet" :members="setMembers" />
        </template>
        <div class="wc-affix-grid"><section v-for="(item, index) in [selected, currentEquipment]" :key="index"><h3>{{ index === 0 ? '此件词条' : '在身词条' }}</h3><p v-for="(affix, affixIndex) in item?.extraData?.affixes ?? []" :key="affixIndex">{{ affix.name }} · {{ statName(affix.stat) }} {{ signed(affix.value) }}</p><p v-if="!item?.extraData?.affixes?.length" class="wc-detail-note">{{ !item ? '槽位空置' : item.extraData?.affixes ? '无随机词条' : '词条尚未记录' }}</p></section></div>
        <button v-if="selected.status !== 'LISTED'" type="button" class="wc-inline-button" :disabled="actionLocked" @click="emit('forge', selected.id); selectedId = null">{{ selected.extraData?.pendingAffixes ? '回器房确认洗练 →' : '前往器房淬炼 →' }}</button>
        <p v-if="equipHint(selected)" class="wc-detail-note">{{ equipHint(selected) }}</p>
        <div class="wc-detail-actions"><PixelButton v-if="selected.status === 'EQUIPPED'" type="button" :disabled="actionLocked || !!equipHint(selected)" @click="act('unequip')">{{ busy ? '正在卸下…' : '卸下装备' }}</PixelButton><PixelButton v-else type="button" tone="gold" :disabled="actionLocked || !!equipHint(selected)" @click="act('equip')">{{ busy ? '正在穿戴…' : currentEquipment ? '替换并穿戴' : '穿戴装备' }}</PixelButton><button v-if="recyclable(selected)" type="button" class="wc-inline-button wc-recycle-button" :disabled="actionLocked" @click="prepareRecycle([selected.id])">炼化回收 · +{{ recycleValue(selected) }} 灵石</button></div>
      </template>
      <template v-else-if="usable(selectedConfig)">
        <template v-if="selectedConfig?.useEffect?.type === 'HEAL' || selectedConfig?.useEffect?.type === 'RESTORE_MP'"><p class="wc-detail-subtitle">{{ selectedConfig.useEffect.type === 'HEAL' ? `气血 ${store.player?.hp} / ${store.player?.maxHp}` : `灵力 ${store.player?.mp} / ${store.player?.maxMp}` }}</p><p class="wc-detail-note">预计恢复 {{ recovery(selectedConfig) }} 点，服用消耗 1 颗。</p></template>
        <template v-if="selectedConfig?.useEffect?.type === 'DUAL_RECOVERY'">
          <p class="wc-detail-subtitle">气血 {{ store.player?.hp }} / {{ store.player?.maxHp }} · 灵力 {{ store.player?.mp }} / {{ store.player?.maxMp }}</p>
          <p class="wc-detail-note">预计恢复气血 {{ recovery(selectedConfig, true) }} 点、灵力 {{ recovery(selectedConfig, false) }} 点，服用消耗 1 颗。</p>
        </template>
        <p v-if="selectedConfig?.useEffect?.type === 'EXP_BUFF'" class="wc-detail-note">每次续香 {{ selectedConfig.useEffect.durationHours }} 小时，最多累积 {{ selectedConfig.useEffect.maxHours }} 小时。混用时保留较高的修为加成。</p>
        <p v-if="selectedConfig?.useEffect?.type === 'PERMANENT_STAT'" class="wc-detail-subtitle">已服用 {{ store.player?.elixirUsage?.[selected.itemCode] ?? 0 }} / {{ selectedConfig.useEffect.maxUseCount ?? 10 }} 颗 · 剩余可服 {{ Math.max(0, (selectedConfig.useEffect.maxUseCount ?? 10) - (store.player?.elixirUsage?.[selected.itemCode] ?? 0)) }} 颗</p>
        <p v-if="selectedConfig?.learnsSkillCode" class="wc-detail-subtitle">研读后消耗 1 本书卷，领悟对应功法或神通。</p>
        <p v-if="useHint(selected, selectedConfig)" class="wc-detail-note">{{ useHint(selected, selectedConfig) }}</p>
        <div class="wc-detail-actions"><PixelButton type="button" tone="gold" :disabled="actionLocked || !!useHint(selected, selectedConfig)" @click="act('use')">{{ busy ? '正在使用…' : selectedConfig?.learnsSkillCode ? '研读 1 本书卷' : selectedConfig?.useEffect?.type === 'EXP_BUFF' ? '燃香 1 次' : '服用 1 颗' }}</PixelButton><RouterLink v-if="selectedConfig?.learnsSkillCode && store.player?.skills.some(skill => skill.skillCode === selectedConfig?.learnsSkillCode)" to="/skills" class="wc-inline-link">前往装配 →</RouterLink></div>
      </template>
      <p v-else-if="selectedConfig?.code === 'item_substitute_doll'" class="wc-detail-note wc-detail-subtitle">请随身放在储物袋中，野外战败或高阶渡劫致死时自动消耗一只，保留一成半气血。</p>
      <p v-else-if="selectedConfig?.usableInTribulation || ['THUNDER_WARD', 'LIGHTNING_TALISMAN', 'SUBSTITUTE_DOLL'].includes(selectedConfig?.useEffect?.type ?? '')" class="wc-detail-note wc-detail-subtitle">此物用于渡雷劫，请在突破渡劫时使用或随身携带生效。</p>
      <p v-else-if="selectedConfig?.usableInRaid" class="wc-detail-note wc-detail-subtitle">{{ selectedConfig.usableInBattle ? '野外与秘境均可使用' : '仅供秘境共讨时救治队友' }}，每场限用 {{ selectedConfig.combatUseLimit }} 次。</p>
      <p v-else-if="selectedConfig?.usableInBattle" class="wc-detail-note wc-detail-subtitle">此药仅用于战斗，请在战局中的丹药栏服用。</p>
      <p v-else-if="!pill || pill.available" class="wc-detail-note wc-detail-subtitle">{{ selectedConfig?.breakthroughBonus || selectedConfig?.useEffect?.type === 'BREAKTHROUGH_RATE_BONUS' ? '突破境界时，可在突破面板选用此丹。' : '此物暂不能直接使用，可妥善收存。' }}</p>
      <RouterLink v-if="selectedConfig?.breakthroughBonus || selectedConfig?.useEffect?.type === 'BREAKTHROUGH_RATE_BONUS'" to="/idle" class="wc-inline-link">前往洞府突破 →</RouterLink>
      <p v-if="notice" class="wc-detail-success" role="status">{{ notice }}</p>
      <div v-if="error || (needsRefresh && !busy)" class="wc-detail-error" role="alert"><p>{{ needsRefresh ? '操作已完成，资料同步失败。请刷新角色后继续。' : error }}</p><button type="button" class="wc-inline-button" :disabled="busy" @click="run(refresh)">{{ busy ? '正在同步…' : '刷新角色' }}</button></div>
    </div>
  </PixelModal>
  <MarketSellModal v-if="listingId != null" :initial-item-id="listingId" @close="listingId = undefined" @listed="listed" />
  <PixelModal v-if="recycleOpen" title="确认炼化回收" :dismissible="!busy" @close="closeRecycle">
    <div class="wc-recycle-dialog">
      <p class="wc-recycle-summary">
        <img :src="assetUrl('icons/回收熔炉.png')" alt="" width="32" height="32" />
        <span>将回收 {{ recycleItems.length }} 件未穿戴法器，预计获得 <b>{{ recycleTotal }} 灵石</b><b v-if="recycledStones">、洗练灵石 ×{{ recycledStones }}</b>。回收后无法撤销。</span>
      </p>
      <p v-if="recycleHasHighTier" class="wc-recycle-warning">包含高阶法宝：{{ recycleItems.filter(item => ['EPIC', 'LEGENDARY'].includes(rarityCode(config(item)))).map(name).join('、') }}。请再次确认是否炼化。</p>
      <ul><li v-for="item in recycleItems" :key="item.id"><span>{{ name(item) }} · {{ rarityLabel(config(item)) }}</span><small>{{ item.extraData?.affixes?.map(a => a.name + signed(a.value)).join(' · ') || '无词条' }}</small><b>+{{ recycleValue(item) }}</b></li></ul>
      <p v-if="error || lockReason" class="error-text" role="alert">{{ error || lockReason }}</p>
      <div class="dialog-actions">
        <PixelButton type="button" :disabled="busy" @click="closeRecycle">返回检查</PixelButton>
        <PixelButton type="button" tone="gold" :disabled="actionLocked || !recycleItems.length" @click="recycle">{{ busy ? '正在炼化…' : `确认回收 ${recycleItems.length} 件` }}</PixelButton>
      </div>
    </div>
  </PixelModal>
</template>
