<script setup lang="ts">
import { assetUrl } from '../utils/assets'
import { computed, nextTick, ref, watch } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { rarityLabel, rarityStyle } from '../utils/rarity'
import { useActiveBattle } from '../composables/useActiveBattle'
import { signed } from '../utils/gameplay'
import type { MessageResult, OwnedSkill, SkillData } from '../types'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelModal from './pixel/PixelModal.vue'
import SkillActions from './SkillActions.vue'
import '../styles/collection.css'

const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, notice, run } = usePlayerAction()
const filter = ref('ALL'), search = ref(''), needsRefresh = ref(false)
const focusCode = ref(''), detailsOpen = ref(false)
const inspector = ref<HTMLElement>()
const skills = computed(() => data.bundle?.skills ?? [])
const learned = computed(() => store.player?.skills ?? [])
const rarityOrder: Record<string, number> = { COMMON: 0, UNCOMMON: 1, RARE: 2, EPIC: 3, LEGENDARY: 4 }
const learnedEntries = computed(() => learned.value
  .map(owned => ({ owned, skill: skills.value.find(skill => skill.code === owned.skillCode) }))
  .filter((entry): entry is { owned: OwnedSkill; skill: SkillData } => !!entry.skill)
  .sort((a, b) => Number(b.owned.isMainCultivation) - Number(a.owned.isMainCultivation)
    || (a.owned.combatSlot ?? Number.MAX_SAFE_INTEGER) - (b.owned.combatSlot ?? Number.MAX_SAFE_INTEGER)
    || a.skill.type.localeCompare(b.skill.type)
    || (rarityOrder[b.skill.rarity ?? 'COMMON'] ?? 0) - (rarityOrder[a.skill.rarity ?? 'COMMON'] ?? 0)))
const mainOwned = computed(() => learned.value.find(skill => skill.isMainCultivation))
const main = computed(() => skills.value.find(skill => skill.code === mainOwned.value?.skillCode))
const combatSlots = computed(() => [1, 2, 3, 4].map(slot => {
  const skill = learned.value.find(skill => skill.combatSlot === slot)
  return { slot, owned: skill, config: skills.value.find(entry => entry.code === skill?.skillCode) }
}))
const filters = [{ code: 'ALL', name: '全部已学' }, { code: 'CULTIVATION', name: '修炼功法' }, { code: 'COMBAT', name: '战斗神通' }]
const visibleSkills = computed(() => learnedEntries.value
  .filter(({ skill }) => (filter.value === 'ALL' || skill.type === filter.value)
    && `${skill.name} ${skill.description ?? ''} ${skill.code}`.toLocaleLowerCase().includes(search.value.trim().toLocaleLowerCase()))
  .map(({ skill, owned }) => {
    const rank = progress(skill, owned)
    const status = owned.isMainCultivation ? '主修' : owned.combatSlot ? '槽 ' + owned.combatSlot : ''
    const effect = skill.type === 'COMBAT'
      ? `耗灵 ${skill.mpCost} · 冷却 ${skill.cooldown} 回合` + (skill.damageMultiplier ? ' · 基础倍率 ×' + skill.damageMultiplier : '')
      : bonuses(skill, rank.level)
    return { skill, owned, rank, status, effect }
  }))
const focusSkill = computed(() => visibleSkills.value.find(entry => entry.skill.code === focusCode.value))
watch([filter, search], () => { focusCode.value = ''; detailsOpen.value = false }, { flush: 'sync' })
function clearFilters() { filter.value = 'ALL'; search.value = '' }
function selectSkill(code: string) {
  if (busy.value) return
  // An equipped slot can be inspected even while the shelf is filtered.
  if (!visibleSkills.value.some(entry => entry.skill.code === code)) clearFilters()
  detailsOpen.value = focusCode.value === code
  focusCode.value = code
  if (!detailsOpen.value) void nextTick(() => inspector.value?.scrollIntoView({ block: 'nearest' }))
  if (!needsRefresh.value) error.value = notice.value = ''
}
const scrolls = computed(() => {
  const inBag = new Set(store.player?.items.filter(i => i.status === 'BAG' && i.quantity > 0).map(i => i.itemCode))
  return data.bundle?.items.filter(item => item.learnsSkillCode && inBag.has(item.code) && !owned(item.learnsSkillCode)) ?? []
})
const mainRank = computed(() => main.value && mainOwned.value ? progress(main.value, mainOwned.value).level : mainOwned.value?.level)
const mainBonus = computed(() => main.value ? bonuses(main.value, mainRank.value ?? 1) : '')
const unreadScrollCount = computed(() => (store.player?.items ?? []).reduce((count, item) => {
  if (item.status !== 'BAG' || item.quantity <= 0) return count
  const config = data.bundle?.items.find(entry => entry.code === item.itemCode)
  return config?.learnsSkillCode && !learned.value.some(skill => skill.skillCode === config.learnsSkillCode)
    ? count + item.quantity : count
}, 0))
const { inActiveBattle } = useActiveBattle()
const actionLocked = computed(() => inActiveBattle.value || !!store.player?.activeTribulation || busy.value || needsRefresh.value)
function count(code: string) { return learnedEntries.value.filter(entry => code === 'ALL' || entry.skill.type === code).length }
function owned(code: string) { return learned.value.find(skill => skill.skillCode === code) }
function progress(skill: SkillData, entry: OwnedSkill) {
  const value = entry.proficiency
  const thresholds = skill.type === 'CULTIVATION' ? [15, 50, 120] : [10, 30, 80]
  // Older saves can have enough proficiency for a rank before the next win persists it.
  const level = Math.min(4, Math.max(entry.level, 1 + thresholds.filter(n => value >= n).length))
  const next = thresholds[level - 1]
  return { level, value, percentage: next ? value / next * 100 : 100,
    label: next ? '升重还需 ' + (next - value) + ' 点熟练度' : '已达第四重' }
}
function unlocked(skill: SkillData) { return !!store.player && store.player.realmOrder >= skill.unlockRealmOrder }
function requiredRealm(skill: SkillData) { return data.bundle?.realms.find(realm => realm.order === skill.unlockRealmOrder)?.name ?? `境界序位 ${skill.unlockRealmOrder}` }
function bonuses(skill: SkillData, level: number) {
  const bonus = skill.passiveBonus, parts: string[] = []
  const percent = 100 + (level - 1) * 8
  if (bonus?.idleExpMultiplier !== undefined) parts.push(`挂机修为 ${signed(Number((bonus.idleExpMultiplier * percent).toFixed(1)))}%`)
  if (bonus?.idleStonesMultiplier) parts.push(`挂机灵石 ${signed(Number((bonus.idleStonesMultiplier * 100).toFixed(1)))}%`)
  for (const [field, label] of [['maxHpFlat', '气血'], ['maxMpFlat', '灵力'], ['atkFlat', '攻击'], ['defFlat', '防御'], ['spdFlat', '身法']] as const) {
    const value = bonus?.[field]
    if (value) parts.push(`${label} ${signed(Math.round(value * percent / 100))}`)
  }
  return parts.join(' · ')
}
async function refresh() { await store.refresh(); needsRefresh.value = false }
async function setMain(skill: SkillData) {
  if (actionLocked.value || skill.type !== 'CULTIVATION' || !owned(skill.code) || !unlocked(skill) || owned(skill.code)?.isMainCultivation) return
  await run(async () => {
    const result = await api<MessageResult>('/skill/main', { skillCode: skill.code })
    notice.value = result.message; journal.log(result.message)
    needsRefresh.value = true; await refresh()
  })
}
async function setSlot(skillCode: string, slot: number | null) {
  const skill = skills.value.find(skill => skill.code === skillCode)
  if (actionLocked.value || !skill || skill.type !== 'COMBAT' || !owned(skillCode) || !unlocked(skill)) return
  if (slot !== null && (![1, 2, 3, 4].includes(slot) || owned(skillCode)?.combatSlot === slot)) return
  if (slot === null && !owned(skillCode)?.combatSlot) return
  await run(async () => {
    const result = await api<MessageResult>('/skill/slot', { skillCode, slot })
    notice.value = result.message; journal.log(result.message)
    needsRefresh.value = true; await refresh()
  })
}
</script>

<template>
  <PixelPanel class="collection-panel wc-collection wc-skills" :aria-busy="busy">
    <header class="wc-heading"><div><span class="wc-kicker">功法神通 · 参悟与装配</span><h2>功行周天</h2></div><span class="wc-count">已学 {{ learned.length }} 门 · 神通 {{ combatSlots.filter(entry => entry.owned).length }}/4</span></header>
    <p v-if="notice" class="wc-feedback wc-success" role="status">{{ notice }}</p>
    <div v-if="error || (needsRefresh && !busy)" class="wc-feedback wc-error" role="alert"><span>{{ needsRefresh ? '操作已完成，角色资料未同步。请先刷新再继续。' : error }}</span><button type="button" :disabled="busy" @click="run(refresh)">{{ busy ? '正在同步…' : '刷新角色' }}</button></div>
    <div class="wc-inventory-layout">
      <aside class="wc-equipment" aria-label="周天装配栏">
        <div class="wc-section-heading"><h3>当前主修</h3><span v-if="mainOwned">第 {{ mainRank }} 重 · 熟练度 {{ mainOwned.proficiency }}</span></div>
        <div class="wc-equipment-slot" :class="{ 'wc-slot-filled': main }" :style="main && rarityStyle(main)">
          <button v-if="main" type="button" :aria-label="main.name + '，当前主修，查看详情'" @click="selectSkill(main.code)">
            <span class="wc-rarity-frame"><img :src="assetUrl('icons/' + (main.icon || '功法书卷.png'))" alt="" width="36" height="36" /></span>
            <strong>{{ main.name }}</strong>
          </button>
          <div v-else class="wc-slot-empty"><strong>{{ mainOwned ? '功法详情暂缺' : '尚未选定主修' }}</strong></div>
        </div>
        <p v-if="mainBonus" class="wc-main-bonus">{{ mainBonus }}</p>

        <div class="wc-section-heading skill-slots-heading"><h3>四御神通</h3><span>战斗快捷键 1–4</span></div>
        <div class="wc-equipment-grid">
          <div v-for="{ slot, owned: equipped, config } in combatSlots" :key="slot" class="wc-equipment-slot" :class="{ 'wc-slot-filled': config }"
            :style="config && rarityStyle(config)">
            <template v-if="equipped && config">
              <button type="button" :aria-label="`第${slot}槽的${config.name}，查看详情`" @click="selectSkill(config.code)">
                <span class="wc-slot-label">{{ slot }}</span>
                <span class="wc-rarity-frame"><img :src="assetUrl('icons/' + (config.icon || '功法书卷.png'))" alt="" width="36" height="36" /></span>
                <strong>{{ config.name }}</strong>
              </button>
              <button type="button" class="wc-slot-remove" :disabled="actionLocked || !unlocked(config)"
                :aria-label="`移除第${slot}槽的${config.name}`" @click="setSlot(equipped.skillCode, null)">×</button>
            </template>
            <div v-else class="wc-slot-empty"><span class="wc-slot-label">{{ slot }}</span><span class="wc-slot-mark" aria-hidden="true">＋</span><strong>{{ equipped ? equipped.skillCode : '待装配' }}</strong></div>
          </div>
        </div>
        <section v-if="unreadScrollCount" class="skill-scrolls" aria-label="可研读的书卷">
          <RouterLink to="/bag">可研读 {{ unreadScrollCount }} 本 · 储物袋 →</RouterLink>
          <RouterLink v-for="scroll in scrolls" :key="scroll.code" :to="{ path: '/bag', query: { book: scroll.code } }">{{ scroll.name }} · 前往参悟</RouterLink>
        </section>
      </aside>

      <section class="wc-bag-shelf" aria-labelledby="wc-library-title">
        <div class="wc-section-heading"><h3 id="wc-library-title">传承典籍</h3><span>点击查看详情</span></div>
        <div class="wc-tool-row">
          <div class="wc-filters" role="group" aria-label="功法神通分类">
            <button v-for="tab in filters" :key="tab.code" type="button" :aria-pressed="filter === tab.code"
              @click="filter = tab.code">{{ tab.name }}<span>{{ count(tab.code) }}</span></button>
          </div>
          <label class="wc-search"><span class="wc-visually-hidden">搜寻功法或神通</span><input v-model="search" type="search" placeholder="搜寻功法或神通" autocomplete="off" /></label>
        </div>
        <p class="wc-result-count" role="status">当前 {{ visibleSkills.length }} 门<span>含主修及已装配神通</span></p>
        <ul v-if="visibleSkills.length" class="wc-item-grid">
          <li v-for="{ skill, rank, status } in visibleSkills" :key="skill.code">
            <button type="button" class="wc-item-card" :class="{ 'wc-item-equipped': status, 'wc-item-selected': focusCode === skill.code }"
              :style="rarityStyle(skill)" :aria-pressed="focusCode === skill.code"
              :aria-label="`${skill.name}，${rarityLabel(skill)}，第${rank.level}重，${status || '已学会'}，查看详情`"
              @click="selectSkill(skill.code)">
              <span v-if="status" class="wc-item-top"><span class="wc-equipped-badge">{{ status }}</span></span>
              <span class="wc-item-icon"><img :src="assetUrl('icons/' + (skill.icon || '功法书卷.png'))" alt="" width="42" height="42" /><b>{{ rank.level }}重</b></span>
              <strong>{{ skill.name }}</strong>
            </button>
          </li>
          <li v-for="index in Math.max(0, 24 - visibleSkills.length)" :key="'empty-' + index" aria-hidden="true" class="bag-space"></li>
        </ul>
        <div v-else class="wc-empty">
          <span aria-hidden="true">卷</span>
          <h3>{{ learnedEntries.length ? '未寻得相符典籍' : skills.length ? '尚未领悟功法神通' : '功法资料尚未同步' }}</h3>
          <p>{{ learnedEntries.length ? '试试其他分类，或更换搜寻文字。' : '可前往山海历练或坊市寻缘。' }}</p>
          <button v-if="filter !== 'ALL' || search" type="button" class="wc-inline-button" @click="clearFilters">查看全部已学</button>
          <RouterLink v-else to="/explore" class="wc-inline-link">前往历练 →</RouterLink>
        </div>
        <footer v-if="focusSkill" ref="inspector" class="bag-inspector" aria-live="polite">
          <div>
            <strong :style="rarityStyle(focusSkill.skill)">{{ focusSkill.skill.name }} · 第 {{ focusSkill.rank.level }} 重 · {{ rarityLabel(focusSkill.skill) }}</strong>
            <small>{{ focusSkill.effect || focusSkill.skill.description }}</small>
            <small v-if="!unlocked(focusSkill.skill)">达到{{ requiredRealm(focusSkill.skill) }}后可装配</small>
          </div>
          <button type="button" class="pixel-button" @click="detailsOpen = true">详情</button>
          <SkillActions :skill="focusSkill.skill" :owned="focusSkill.owned" :disabled="actionLocked || !unlocked(focusSkill.skill)" @main="setMain" @slot="setSlot" />
        </footer>
        <p class="wc-library-note wc-library-footnote">切换主修会先结算原功法的挂机所得。战斗或渡劫中无法更换主修或神通。</p>
      </section>
    </div>
  </PixelPanel>

  <PixelModal v-if="detailsOpen && focusSkill" :title="focusSkill.skill.name" :dismissible="!busy" @close="detailsOpen = false">
    <div class="wc-item-detail" :aria-busy="busy">
      <div class="wc-detail-intro">
        <span class="wc-rarity-frame" :style="rarityStyle(focusSkill.skill)">
          <img :src="assetUrl('icons/' + (focusSkill.skill.icon || '功法书卷.png'))" alt="" width="68" height="68" />
        </span>
        <div>
          <p>{{ focusSkill.skill.description }}</p>
          <p class="wc-detail-meta">
            <b class="wc-rarity-tag" :style="rarityStyle(focusSkill.skill)">{{ rarityLabel(focusSkill.skill) }}</b>
            {{ focusSkill.skill.type === 'CULTIVATION' ? '修炼功法' : '战斗神通' }} · 第 {{ focusSkill.rank.level }} 重 · {{ focusSkill.status || '已学会' }}
          </p>
        </div>
      </div>
      <p v-if="focusSkill.effect" class="wc-detail-subtitle">{{ focusSkill.skill.type === 'CULTIVATION' ? '主修加成 · ' : '' }}{{ focusSkill.effect }}</p>
      <div class="wc-proficiency">
        <div><span>熟练度 · 累计 {{ focusSkill.rank.value }}</span><strong>{{ focusSkill.rank.label }}</strong></div>
        <div class="wc-proficiency-track" role="progressbar" :aria-label="focusSkill.skill.name + '熟练度'"
          :aria-valuenow="Math.floor(focusSkill.rank.percentage)" :aria-valuetext="focusSkill.rank.label">
          <span :style="{ width: focusSkill.rank.percentage + '%' }"></span>
        </div>
      </div>
      <p v-if="focusSkill.skill.type === 'CULTIVATION'" class="wc-detail-note">主修心法熟练度达 15、50、120 时升重，每重增加基础挂机修为加成与常驻属性的 8%。</p>
      <p v-else class="wc-detail-note">战斗神通熟练度达 10、30、80 时升重，每重威力提升 8%。再次点击当前槽位可移出神通。</p>
      <p v-if="!unlocked(focusSkill.skill)" class="wc-detail-note">境界要求为{{ requiredRealm(focusSkill.skill) }}，当前暂不能主修或装配。</p>
      <div class="wc-detail-actions">
        <SkillActions :skill="focusSkill.skill" :owned="focusSkill.owned" :disabled="actionLocked || !unlocked(focusSkill.skill)" @main="setMain" @slot="setSlot" />
      </div>
      <p v-if="notice" class="wc-detail-success" role="status">{{ notice }}</p>
      <p v-if="error || (needsRefresh && !busy)" class="wc-detail-error" role="alert">{{ needsRefresh ? '操作已完成，角色资料未同步。请关闭详情并刷新角色。' : error }}</p>
    </div>
  </PixelModal>
</template>
