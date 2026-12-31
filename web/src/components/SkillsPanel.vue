<script setup lang="ts">
import { assetUrl } from '../utils/assets'
import { computed, ref } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { rarityLabel, rarityStyle } from '../utils/rarity'
import { useActiveBattle } from '../composables/useActiveBattle'
import { signed } from '../utils/gameplay'
import type { MessageResult, OwnedSkill, SkillData } from '../types'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'
import '../styles/collection.css'

const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, notice, run } = usePlayerAction()
const filter = ref('ALL'), needsRefresh = ref(false)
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
  .filter(entry => filter.value === 'ALL' || entry.skill.type === filter.value)
  .map(({ skill, owned }) => {
    const rank = progress(skill, owned)
    return { skill, rank, bonus: bonuses(skill, rank.level) }
  }))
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
    <section class="wc-loadout" aria-label="周天装配栏">
      <div class="wc-main-cultivation" aria-labelledby="wc-main-title">
        <span class="wc-rarity-frame" :style="rarityStyle(main)"><img :src="assetUrl('icons/' + (main?.icon ?? '功法书卷.png'))" alt="" width="46" height="46" /></span>
        <div><span class="wc-kicker">当前主修</span><h3 id="wc-main-title">{{ main?.name ?? (mainOwned ? mainOwned.skillCode : '尚未选定主修') }}</h3><p v-if="mainOwned" class="wc-main-level">第 {{ mainRank }} 重 · 熟练度 {{ mainOwned.proficiency }}</p><p v-if="mainBonus" class="wc-main-bonus" :title="mainBonus">{{ mainBonus }}</p><p v-else class="wc-main-note">{{ mainOwned ? '功法详情暂缺，请待资料同步。' : '在下方已学功法中选择主修。' }}</p></div>
      </div>
      <div class="wc-slot-section" aria-labelledby="wc-slots-title"><div class="wc-section-heading"><h3 id="wc-slots-title">四御神通</h3><span>1 / 2 / 3 / 4</span></div>
        <ol class="wc-combat-slots"><li v-for="entry in combatSlots" :key="entry.slot" class="wc-combat-slot" :class="{ 'wc-combat-filled': entry.owned }" :style="rarityStyle(entry.config)">
          <span class="wc-slot-label">{{ entry.slot }}</span><img v-if="entry.owned" :src="assetUrl('icons/' + (entry.config?.icon ?? '功法书卷.png'))" alt="" width="34" height="34" /><span v-else class="wc-empty-skill" aria-hidden="true">＋</span>
          <strong>{{ entry.config?.name ?? (entry.owned ? entry.owned.skillCode : '待装配') }}</strong><button v-if="entry.owned && entry.config" type="button" class="wc-slot-remove" :disabled="actionLocked || !unlocked(entry.config)" :aria-label="`移除第${entry.slot}槽的${entry.config.name}`" @click="setSlot(entry.owned.skillCode, null)">×</button>
        </li></ol>
      </div>
    </section>
    <section aria-labelledby="wc-library-title">
      <RouterLink v-if="unreadScrollCount" to="/bag" class="wc-scroll-prompt">储物袋中有 {{ unreadScrollCount }} 本可研读的功法书卷 → 前往储物袋研读</RouterLink>
      <div class="wc-section-heading"><h3 id="wc-library-title">传承典籍</h3><span>重数与熟练度随角色同步</span></div>
      <div class="wc-filters" role="group" aria-label="功法神通分类"><button v-for="tab in filters" :key="tab.code" type="button" :aria-pressed="filter === tab.code" @click="filter = tab.code">{{ tab.name }}<span>{{ count(tab.code) }}</span></button></div>
      <p v-if="filter !== 'COMBAT'" class="wc-library-note">主修心法熟练度达 15、50、120 时升重，每重增加基础挂机修为加成与常驻属性的 8%。</p>
      <p v-if="filter !== 'CULTIVATION'" class="wc-library-note">战斗神通熟练度达 10、30、80 时升重，每重威力提升 8%。</p>
      <div class="wc-skill-list"><article v-for="{ skill, rank, bonus } in visibleSkills" :key="skill.code" class="wc-skill-card" :class="{ 'wc-skill-main': owned(skill.code)?.isMainCultivation }" :style="rarityStyle(skill)">
        <span class="wc-rarity-frame wc-skill-icon" :style="rarityStyle(skill)"><img :src="assetUrl('icons/' + skill.icon)" alt="" width="42" height="42" /></span>
        <div class="wc-skill-body">
          <div class="wc-skill-meta"><span class="wc-rarity-tag">{{ rarityLabel(skill) }}</span><span>{{ skill.type === 'CULTIVATION' ? '修炼功法' : '战斗神通' }}</span><span v-if="owned(skill.code)?.isMainCultivation" class="wc-active-badge">当前主修</span><span v-else-if="owned(skill.code)?.combatSlot" class="wc-active-badge">第 {{ owned(skill.code)?.combatSlot }} 槽</span><span v-else>已学会</span></div>
          <h3>{{ skill.name }}<span>第 {{ rank.level }} 重</span></h3>
          <p class="wc-skill-description" :title="skill.description">{{ skill.description }}</p>
          <p v-if="skill.type === 'COMBAT'" class="wc-skill-effect">耗灵 {{ skill.mpCost }} · 冷却 {{ skill.cooldown }} 回合</p><p v-else-if="bonus" class="wc-skill-effect" :title="bonus">主修加成 · {{ bonus }}</p>
          <div class="wc-proficiency"><div><span>熟练度</span><strong>累计 {{ rank.value }}</strong></div>
            <div class="wc-proficiency-track" role="progressbar" :aria-label="skill.name + '熟练度'" :aria-valuenow="Math.floor(rank.percentage)" :aria-valuetext="rank.label"><span :style="{width: rank.percentage + '%', backgroundColor:'#709d78'}"></span></div>
            <small>{{ rank.label }}</small>
          </div>
          <p v-if="!unlocked(skill)" class="wc-requirement">境界要求：{{ requiredRealm(skill) }}。{{ owned(skill.code) ? '当前暂不能主修或装配。' : '达到后方可研读。' }}</p>
          <div class="wc-skill-actions">
            <PixelButton v-if="skill.type === 'CULTIVATION'" type="button" :disabled="actionLocked || !unlocked(skill) || owned(skill.code)?.isMainCultivation" @click="setMain(skill)">{{ owned(skill.code)?.isMainCultivation ? '正在主修' : '设为主修' }}</PixelButton>
            <div v-else-if="skill.type === 'COMBAT'" class="wc-skill-slot-keys" aria-label="选择神通槽位"><span>装配</span><button v-for="slot in [1, 2, 3, 4]" :key="slot" type="button" :class="{ active: owned(skill.code)?.combatSlot === slot }" :disabled="actionLocked || !unlocked(skill)" :aria-label="`${skill.name}装配到第${slot}槽`" @click="setSlot(skill.code, owned(skill.code)?.combatSlot === slot ? null : slot)">[{{ slot }}]</button></div>
          </div>
        </div>
      </article></div>
      <p v-if="!visibleSkills.length" class="wc-empty-text">{{ skills.length ? '尚未领悟此类传承，可前往山海历练或坊市寻缘。' : '功法资料尚未同步，请稍后重试。' }}</p>
      <p class="wc-library-note wc-library-footnote">切换主修会先结算原功法的挂机所得；战斗中无法更换主修、装配或移出神通。</p>
    </section>
  </PixelPanel>
</template>
