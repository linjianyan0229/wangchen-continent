<script setup lang="ts">
import { computed, nextTick, ref } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { equipmentStat, signed, statLabels, statName } from '../utils/gameplay'
import type { ItemData, MessageResult, OwnedItem } from '../types'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'
import '../styles/collection.css'

const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, notice, run } = usePlayerAction()
const selectedId = ref<number | null>(null)
const filter = ref('ALL'), search = ref(''), needsRefresh = ref(false)
const heading = ref<HTMLElement>()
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
const selected = computed(() => items.value.find(item => item.id === selectedId.value))
const selectedConfig = computed(() => selected.value ? config(selected.value) : undefined)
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
const actionLocked = computed(() => busy.value || needsRefresh.value)

function config(item: OwnedItem) { return data.bundle?.items.find(entry => entry.code === item.itemCode) }
function name(item: OwnedItem) { return config(item)?.name ?? item.itemCode }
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
  if (itemData.learnsSkillCode) {
    if (store.player.skills.some(skill => skill.skillCode === itemData.learnsSkillCode)) return '已经领悟，无需重复研读。'
    const skill = data.bundle?.skills.find(skill => skill.code === itemData.learnsSkillCode)
    if (!skill) return '功法资料暂缺，请刷新后重试。'
    return store.player.realmOrder < skill.unlockRealmOrder ? `需达到${realmName(skill.unlockRealmOrder)}方可研读。` : ''
  }
  if (itemData.useEffect?.type === 'HEAL') return store.player.hp >= store.player.maxHp ? '气血已满，无需服用。' : ''
  if (itemData.useEffect?.type === 'RESTORE_MP') return store.player.mp >= store.player.maxMp ? '灵力已满，无需服用。' : ''
  return ''
}
function equipHint(item: OwnedItem) {
  if (!config(item)) return '物品资料暂缺，请刷新后重试。'
  if (item.status === 'EQUIPPED') return ''
  if (item.status !== 'BAG' || item.quantity !== 1 || !slots.some(slot => slot.code === itemSlot(item))) return '当前物品不能穿戴。'
  return ''
}
function usable(itemData: ItemData | undefined) {
  return !!itemData?.learnsSkillCode || ['HEAL', 'RESTORE_MP'].includes(itemData?.useEffect?.type ?? '')
}
function recovery(itemData: ItemData) {
  const player = store.player, effect = itemData.useEffect
  if (!player || !effect) return null
  const hp = effect.type === 'HEAL'
  const maximum = hp ? player.maxHp : player.maxMp, current = hp ? player.hp : player.mp
  return Math.max(0, Math.min(maximum - current, Math.floor((effect.flatAmount ?? 0) + maximum * (hp ? effect.maxHpRatio ?? 0 : effect.maxMpRatio ?? 0))))
}
function selectItem(item: OwnedItem) {
  if (busy.value) return
  selectedId.value = item.id
  error.value = ''; notice.value = ''
}
function clearFilters() { filter.value = 'ALL'; search.value = '' }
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
    const result = await api<MessageResult>(`/item/${action}`, { itemId: item.id })
    notice.value = result.message; journal.log(result.message)
    needsRefresh.value = true
    await refresh()
  })
}
</script>

<template>
  <PixelPanel class="collection-panel wc-collection wc-inventory" :aria-busy="busy">
    <header class="wc-heading">
      <div><span class="wc-kicker">储物袋 · 法器与珍藏</span><h2 ref="heading" tabindex="-1">袖里乾坤</h2></div>
      <span class="wc-count">藏物 {{ items.length }} 项 · 已穿戴 {{ equipped.length }}/4</span>
    </header>
    <p v-if="notice" class="wc-feedback wc-success" role="status">{{ notice }}</p>
    <div v-if="error || (needsRefresh && !busy)" class="wc-feedback wc-error" role="alert"><span>{{ needsRefresh ? '操作已完成，角色资料未同步。请先刷新再继续。' : error }}</span><button type="button" :disabled="busy" @click="run(refresh)">{{ busy ? '正在同步…' : '刷新角色' }}</button></div>
    <div class="wc-inventory-layout">
      <aside class="wc-equipment" aria-labelledby="wc-equipment-title">
        <div class="wc-section-heading"><h3 id="wc-equipment-title">随身法器</h3><span>四位护身</span></div>
        <div class="wc-equipment-grid">
          <div v-for="slot in equipmentSlots" :key="slot.code" class="wc-equipment-slot" :class="{ 'wc-slot-filled': slot.item }">
            <button v-if="slot.item" type="button" :aria-label="`${slot.name}：${name(slot.item)}，查看属性或卸下`" @click="selectItem(slot.item)">
              <span class="wc-slot-label">{{ slot.name }}</span><img :src="`/assets/icons/${config(slot.item)?.icon ?? 'icon_storage_bag.png'}`" alt="" width="48" height="48" /><strong>{{ name(slot.item) }}</strong><small>查看 / 卸下</small>
            </button>
            <div v-else class="wc-slot-empty"><span class="wc-slot-label">{{ slot.name }}</span><span class="wc-slot-mark" aria-hidden="true">{{ slot.mark }}</span><strong>未穿戴</strong><small>等待机缘</small></div>
          </div>
        </div>
        <section class="wc-player-stats" aria-labelledby="wc-stats-title"><h3 id="wc-stats-title">当前汇总属性</h3><dl><div v-for="stat in statLabels" :key="stat.key"><dt>{{ stat.key === 'spd' ? '速度' : stat.label }}</dt><dd>{{ store.player?.[stat.key] ?? '—' }}</dd></div></dl><p>含境界、装备与主修加成，以当前角色结算为准。</p></section>
      </aside>
      <section class="wc-bag-shelf" aria-labelledby="wc-bag-title">
        <div class="wc-section-heading"><h3 id="wc-bag-title">行囊藏物</h3><span>点击查看详情</span></div>
        <div class="wc-filters" role="group" aria-label="物品分类"><button v-for="tab in filters" :key="tab.code" type="button" :aria-pressed="filter === tab.code" @click="filter = tab.code">{{ tab.name }}<span>{{ count(tab.code) }}</span></button></div>
        <label class="wc-search"><span>搜寻藏物</span><input v-model="search" type="search" placeholder="输入物品名称或描述" autocomplete="off" /></label>
        <p class="wc-result-count" role="status">当前 {{ visibleItems.length }} 项<span>含已穿戴装备</span></p>
        <ul v-if="visibleItems.length" class="wc-item-grid">
          <li v-for="item in visibleItems" :key="item.id"><button type="button" class="wc-item-card" :class="{ 'wc-item-equipped': item.status === 'EQUIPPED' }" :aria-label="`${name(item)}，${category(item)}，数量${item.quantity}，${status(item)}，查看详情`" @click="selectItem(item)">
            <span class="wc-item-top"><span>{{ category(item) }}</span><span v-if="item.status === 'EQUIPPED'" class="wc-equipped-badge">已穿戴</span></span>
            <span class="wc-item-icon"><img :src="`/assets/icons/${config(item)?.icon ?? 'icon_storage_bag.png'}`" alt="" width="64" height="64" /><b>×{{ item.quantity }}</b></span>
            <strong>{{ name(item) }}</strong><span class="wc-item-description">{{ config(item)?.description ?? '物品资料暂缺，请刷新后查看。' }}</span><span class="wc-item-link">{{ item.category === 'EQUIP' ? '属性与对比 →' : '查看详情 →' }}</span>
          </button></li>
        </ul>
        <div v-else class="wc-empty"><span aria-hidden="true">藏</span><h3>{{ items.length ? '未寻得相符藏物' : '行囊尚空' }}</h3><p>{{ items.length ? '试试其他分类，或更换搜寻文字。' : '前往山野历练，收集属于你的机缘。' }}</p><button v-if="filter !== 'ALL' || search" type="button" class="wc-inline-button" @click="clearFilters">查看全部藏物</button><RouterLink v-else to="/explore" class="wc-inline-link">前往历练 →</RouterLink></div>
      </section>
    </div>
  </PixelPanel>
  <PixelModal v-if="selected" :title="name(selected)" :dismissible="!busy" @close="selectedId = null">
    <div class="wc-item-detail" :aria-busy="busy">
      <div class="wc-detail-intro"><img :src="`/assets/icons/${selectedConfig?.icon ?? 'icon_storage_bag.png'}`" alt="" width="68" height="68" /><div><p>{{ selectedConfig?.description ?? '物品资料暂缺，请刷新后查看。' }}</p><p class="wc-detail-meta">{{ category(selected) }} · 持有 {{ selected.quantity }} 件 · {{ status(selected) }}</p><p class="wc-detail-meta">品级：尚未标注</p></div></div>
      <template v-if="selected.category === 'EQUIP'">
        <p class="wc-detail-subtitle">{{ slotName(selected) }}位 · {{ currentEquipment ? `当前穿戴：${name(currentEquipment)}` : '当前空置' }}</p>
        <template v-if="selectedConfig">
          <table class="wc-compare"><caption>{{ selected.status === 'EQUIPPED' ? '当前装备属性（基础与已记录词条）' : '换装对比（基础与已记录词条）' }}</caption><thead><tr><th scope="col">属性</th><th scope="col">此件</th><th scope="col">在身</th><th scope="col">变化</th></tr></thead><tbody><tr v-for="stat in comparison" :key="stat.key"><th scope="row">{{ stat.key === 'spd' ? '速度' : stat.label }}</th><td>{{ stat.value }}</td><td>{{ stat.current ?? '未知' }}</td><td :class="{ 'wc-stat-gain': stat.delta !== null && stat.delta > 0, 'wc-stat-loss': stat.delta !== null && stat.delta < 0 }">{{ stat.delta === null ? '待确认' : signed(stat.delta) }}</td></tr></tbody></table>
          <p v-if="!comparisonComplete" class="wc-detail-note">词条或装备资料尚未完整记录，暂不推算换装变化；穿戴后以实际属性为准。</p>
          <p v-else-if="selected.status === 'BAG'" class="wc-detail-note">变化为此件与当前槽位装备的差值；替换后原装备回到储物袋。</p>
        </template>
        <div class="wc-affix-grid"><section v-for="(item, index) in [selected, currentEquipment]" :key="index"><h3>{{ index === 0 ? '此件词条' : '在身词条' }}</h3><p v-for="(affix, affixIndex) in item?.extraData?.affixes ?? []" :key="affixIndex">{{ affix.name }} · {{ statName(affix.stat) }} {{ signed(affix.value) }}</p><p v-if="!item?.extraData?.affixes?.length" class="wc-detail-note">{{ !item ? '槽位空置' : item.extraData?.affixes ? '无随机词条' : '词条尚未记录' }}</p></section></div>
        <p v-if="equipHint(selected)" class="wc-detail-note">{{ equipHint(selected) }}</p>
        <div class="wc-detail-actions"><PixelButton v-if="selected.status === 'EQUIPPED'" type="button" :disabled="actionLocked || !!equipHint(selected)" @click="act('unequip')">{{ busy ? '正在卸下…' : '卸下装备' }}</PixelButton><PixelButton v-else type="button" tone="gold" :disabled="actionLocked || !!equipHint(selected)" @click="act('equip')">{{ busy ? '正在穿戴…' : currentEquipment ? '替换并穿戴' : '穿戴装备' }}</PixelButton></div>
      </template>
      <template v-else-if="usable(selectedConfig)">
        <template v-if="selectedConfig?.useEffect?.type === 'HEAL' || selectedConfig?.useEffect?.type === 'RESTORE_MP'"><p class="wc-detail-subtitle">{{ selectedConfig.useEffect.type === 'HEAL' ? `气血 ${store.player?.hp} / ${store.player?.maxHp}` : `灵力 ${store.player?.mp} / ${store.player?.maxMp}` }}</p><p class="wc-detail-note">预计恢复 {{ recovery(selectedConfig) }} 点，服用消耗 1 颗。</p></template>
        <p v-if="selectedConfig?.learnsSkillCode" class="wc-detail-subtitle">研读后消耗 1 本书卷，领悟对应功法或神通。</p>
        <p v-if="useHint(selected, selectedConfig)" class="wc-detail-note">{{ useHint(selected, selectedConfig) }}</p>
        <div class="wc-detail-actions"><PixelButton type="button" tone="gold" :disabled="actionLocked || !!useHint(selected, selectedConfig)" @click="act('use')">{{ busy ? '正在使用…' : selectedConfig?.learnsSkillCode ? '研读 1 本书卷' : '服用 1 颗' }}</PixelButton><RouterLink v-if="selectedConfig?.learnsSkillCode && store.player?.skills.some(skill => skill.skillCode === selectedConfig?.learnsSkillCode)" to="/skills" class="wc-inline-link">前往装配 →</RouterLink></div>
      </template>
      <p v-else class="wc-detail-note wc-detail-subtitle">{{ selectedConfig?.breakthroughBonus || selectedConfig?.useEffect?.type === 'BREAKTHROUGH_RATE_BONUS' ? '突破境界时，可在突破面板选用此丹。' : selectedConfig?.useEffect?.type === 'ATTACK_BUFF' ? '此药仅用于战斗，请在战局中的丹药栏服用。' : '此物暂不能直接使用，可妥善收存。' }}</p>
      <RouterLink v-if="selectedConfig?.breakthroughBonus || selectedConfig?.useEffect?.type === 'BREAKTHROUGH_RATE_BONUS'" to="/idle" class="wc-inline-link">前往洞府突破 →</RouterLink>
      <p v-if="notice" class="wc-detail-success" role="status">{{ notice }}</p>
      <div v-if="error || (needsRefresh && !busy)" class="wc-detail-error" role="alert"><p>{{ needsRefresh ? '操作已完成，资料同步失败。请刷新角色后继续。' : error }}</p><button type="button" class="wc-inline-button" :disabled="busy" @click="run(refresh)">{{ busy ? '正在同步…' : '刷新角色' }}</button></div>
    </div>
  </PixelModal>
</template>
