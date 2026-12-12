<script setup lang="ts">
import { computed, ref } from 'vue'
import { api } from '../api'
import { useExploreStore, useGameDataStore, usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { signed } from '../utils/gameplay'
import type { MessageResult, SkillData } from '../types'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'
import '../styles/collection.css'

const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { busy, error, notice, run } = usePlayerAction()
const slotChoices = ref<Record<string, number>>({}), filter = ref('ALL'), needsRefresh = ref(false)
const skills = computed(() => data.bundle?.skills ?? [])
const learned = computed(() => store.player?.skills ?? [])
const mainOwned = computed(() => learned.value.find(skill => skill.isMainCultivation))
const main = computed(() => skills.value.find(skill => skill.code === mainOwned.value?.skillCode))
const combatSlots = computed(() => [1, 2, 3, 4].map(slot => {
  const skill = learned.value.find(skill => skill.combatSlot === slot)
  return { slot, owned: skill, config: skills.value.find(entry => entry.code === skill?.skillCode) }
}))
const filters = [{ code: 'ALL', name: '全部传承' }, { code: 'CULTIVATION', name: '修炼功法' }, { code: 'COMBAT', name: '战斗神通' }, { code: 'LEARNED', name: '已学会' }]
const visibleSkills = computed(() => skills.value.filter(skill => matches(skill, filter.value)))
const actionLocked = computed(() => busy.value || needsRefresh.value)
function matches(skill: SkillData, code: string) { return code === 'ALL' || (code === 'LEARNED' ? !!owned(skill.code) : skill.type === code) }
function count(code: string) { return skills.value.filter(skill => matches(skill, code)).length }
function owned(code: string) { return learned.value.find(skill => skill.skillCode === code) }
function progress(code: string) {
  const value = owned(code)?.proficiency ?? 0
  const next = [10, 30, 80].find(n => value < n)
  return { percentage: next ? value / next * 100 : 100, label: next ? '升重还需 ' + (next - value) + ' 点熟练度' : '已达第四重' }
}
function unlocked(skill: SkillData) { return !!store.player && store.player.realmOrder >= skill.unlockRealmOrder }
function requiredRealm(skill: SkillData) { return data.bundle?.realms.find(realm => realm.order === skill.unlockRealmOrder)?.name ?? `境界序位 ${skill.unlockRealmOrder}` }
function books(skill: SkillData) { return data.bundle?.items.filter(item => item.learnsSkillCode === skill.code) ?? [] }
function bookHeld(skill: SkillData) { return store.player?.items.some(item => item.quantity > 0 && item.status === 'BAG' && books(skill).some(book => book.code === item.itemCode)) ?? false }
function targetSlot(skill: SkillData) { return slotChoices.value[skill.code] ?? owned(skill.code)?.combatSlot ?? combatSlots.value.find(entry => !entry.owned)?.slot ?? 1 }
function replacementName(skill: SkillData) {
  const entry = combatSlots.value.find(entry => entry.slot === targetSlot(skill) && entry.owned?.skillCode !== skill.code)
  return entry?.owned ? entry.config?.name ?? entry.owned.skillCode : ''
}
function slotChange(code: string, event: Event) {
  const value = Number((event.target as HTMLSelectElement).value)
  if ([1, 2, 3, 4].includes(value)) slotChoices.value[code] = value
}
function bonuses(skill: SkillData) {
  const bonus = skill.passiveBonus, parts: string[] = []
  if (bonus?.idleExpMultiplier !== undefined) parts.push(`挂机修为 ${signed(Number((bonus.idleExpMultiplier * 100).toFixed(1)))}%`)
  if (bonus?.maxMpFlat !== undefined && bonus.maxMpFlat !== 0) parts.push(`灵力上限 ${signed(bonus.maxMpFlat)}`)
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
    <section class="wc-main-cultivation" aria-labelledby="wc-main-title">
      <img :src="`/assets/icons/${main?.icon ?? 'icon_skill_scroll.png'}`" alt="" width="66" height="66" />
      <div><span class="wc-kicker">当前主修</span><h3 id="wc-main-title">{{ main?.name ?? (mainOwned ? mainOwned.skillCode : '尚未选定主修') }}</h3><p v-if="mainOwned" class="wc-main-level">第 {{ mainOwned.level }} 重 · 累计熟练度 {{ mainOwned.proficiency }}</p><p v-if="main && bonuses(main)" class="wc-main-bonus">{{ bonuses(main) }}</p><p v-else class="wc-main-note">{{ mainOwned ? '功法详情暂缺，请待资料同步。' : '在下方已学功法中，选择一门作为主修。' }}</p></div>
    </section>
    <section aria-labelledby="wc-slots-title" class="wc-slot-section">
      <div class="wc-section-heading"><h3 id="wc-slots-title">四御神通</h3><span>装配后用于下一场战斗</span></div>
      <ol class="wc-combat-slots"><li v-for="entry in combatSlots" :key="entry.slot" :class="{ 'wc-combat-filled': entry.owned }">
        <span class="wc-slot-label">第 {{ entry.slot }} 槽</span><img v-if="entry.owned" :src="`/assets/icons/${entry.config?.icon ?? 'icon_skill_scroll.png'}`" alt="" width="44" height="44" /><span v-else class="wc-empty-skill" aria-hidden="true">{{ entry.slot }}</span>
        <strong>{{ entry.config?.name ?? (entry.owned ? entry.owned.skillCode : '尚未装配') }}</strong><p v-if="entry.config">耗灵 {{ entry.config.mpCost }} · 冷却 {{ entry.config.cooldown }} 回合</p><p v-else>{{ entry.owned ? '神通资料暂缺' : '从下方已学神通中装配' }}</p>
        <button v-if="entry.owned && entry.config" type="button" class="wc-inline-button" :disabled="actionLocked || !unlocked(entry.config)" :aria-label="`移除第${entry.slot}槽的${entry.config.name}`" @click="setSlot(entry.owned.skillCode, null)">移出此槽</button>
      </li></ol>
    </section>
    <section aria-labelledby="wc-library-title">
      <div class="wc-section-heading"><h3 id="wc-library-title">传承典籍</h3><span>重数与熟练度随角色同步</span></div>
      <div class="wc-filters" role="group" aria-label="功法神通分类"><button v-for="tab in filters" :key="tab.code" type="button" :aria-pressed="filter === tab.code" @click="filter = tab.code">{{ tab.name }}<span>{{ count(tab.code) }}</span></button></div>
      <p class="wc-library-note">战斗神通熟练度达 10、30、80 时升至二、三、四重，每升一重威力提升 8%。</p>
      <div class="wc-skill-list"><article v-for="skill in visibleSkills" :key="skill.code" class="wc-skill-card" :class="{ 'wc-skill-unlearned': !owned(skill.code), 'wc-skill-main': owned(skill.code)?.isMainCultivation }">
        <img :src="`/assets/icons/${skill.icon}`" alt="" width="56" height="56" />
        <div class="wc-skill-body">
          <div class="wc-skill-meta"><span>{{ skill.type === 'CULTIVATION' ? '修炼功法' : '战斗神通' }}</span><span v-if="owned(skill.code)?.isMainCultivation" class="wc-active-badge">当前主修</span><span v-else-if="owned(skill.code)?.combatSlot" class="wc-active-badge">第 {{ owned(skill.code)?.combatSlot }} 槽</span><span v-else>{{ owned(skill.code) ? '已学会' : '尚未领悟' }}</span></div>
          <h3>{{ skill.name }}<span v-if="owned(skill.code)">第 {{ owned(skill.code)?.level }} 重</span></h3><p class="wc-skill-description">{{ skill.description }}</p>
          <p v-if="skill.type === 'COMBAT'" class="wc-skill-effect">消耗 {{ skill.mpCost }} 点灵力 · 冷却 {{ skill.cooldown }} 回合</p><p v-else-if="bonuses(skill)" class="wc-skill-effect">主修加成：{{ bonuses(skill) }}</p>
          <div v-if="owned(skill.code)" class="wc-proficiency"><div><span>熟练度</span><strong>累计 {{ owned(skill.code)?.proficiency }}</strong></div><template v-if="skill.type === 'COMBAT'">
            <div class="wc-proficiency-track" role="progressbar" :aria-label="skill.name + '熟练度'" :aria-valuenow="Math.floor(progress(skill.code).percentage)" :aria-valuetext="progress(skill.code).label"><span :style="{width: progress(skill.code).percentage + '%', backgroundColor:'#709d78'}"></span></div>
            <small>{{ progress(skill.code).label }}</small>
          </template></div>
          <p v-if="!unlocked(skill)" class="wc-requirement">境界要求：{{ requiredRealm(skill) }}。{{ owned(skill.code) ? '当前暂不能主修或装配。' : '达到后方可研读。' }}</p>
          <template v-if="!owned(skill.code)"><p class="wc-requirement">{{ books(skill).length ? bookHeld(skill) ? '储物袋中已有对应书卷，研读后即可领悟。' : `寻得${books(skill).map(book => book.name).join('、')}后研读领悟。` : '尚未获得传承，静候历练机缘。' }}</p><RouterLink v-if="bookHeld(skill)" to="/bag" class="wc-inline-link">前往储物袋研读 →</RouterLink></template>
          <div v-else class="wc-skill-actions">
            <PixelButton v-if="skill.type === 'CULTIVATION'" type="button" :disabled="actionLocked || !unlocked(skill) || owned(skill.code)?.isMainCultivation" @click="setMain(skill)">{{ owned(skill.code)?.isMainCultivation ? '正在主修' : '设为主修' }}</PixelButton>
            <form v-else-if="skill.type === 'COMBAT'" class="wc-slot-form" @submit.prevent="setSlot(skill.code, targetSlot(skill))">
              <label><span>装配至</span><select :aria-label="`${skill.name}的目标槽位`" :value="targetSlot(skill)" :disabled="actionLocked || !unlocked(skill)" @change="slotChange(skill.code, $event)"><option v-for="entry in combatSlots" :key="entry.slot" :value="entry.slot">第 {{ entry.slot }} 槽 · {{ entry.config?.name ?? (entry.owned ? entry.owned.skillCode : '空置') }}</option></select></label>
              <PixelButton type="submit" :disabled="actionLocked || !unlocked(skill) || owned(skill.code)?.combatSlot === targetSlot(skill)">{{ owned(skill.code)?.combatSlot === targetSlot(skill) ? '已在此槽' : replacementName(skill) ? '替换此槽' : '装配神通' }}</PixelButton><button v-if="owned(skill.code)?.combatSlot" type="button" class="wc-inline-button" :disabled="actionLocked || !unlocked(skill)" :aria-label="`移除${skill.name}的槽位装配`" @click="setSlot(skill.code, null)">移出槽位</button>
              <p v-if="replacementName(skill)" class="wc-replacement" aria-live="polite">将移出「{{ replacementName(skill) }}」，再装入「{{ skill.name }}」；原神通仍保留领悟。</p>
            </form>
          </div>
        </div>
      </article></div>
      <p v-if="!visibleSkills.length" class="wc-empty-text">{{ skills.length ? '此分类暂无传承，换一个分类看看。' : '功法资料尚未同步，请稍后重试。' }}</p>
      <p class="wc-library-note wc-library-footnote">切换主修会先结算原功法的挂机所得；战斗中无法更换主修、装配或移出神通。</p>
    </section>
  </PixelPanel>
</template>
