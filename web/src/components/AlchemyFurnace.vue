<script setup lang="ts">
import { assetUrl } from '../utils/assets'
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { RARITIES, rarityCode, rarityStyle } from '../utils/rarity'
import { alchemist } from '../utils/sectIdentity'
import { api } from '../api'
import type { ApiSchema } from '../api/contracts'
import { useActiveBattle } from '../composables/useActiveBattle'
import { usePillDetails } from '../composables/useBreakthroughPreview'
import { useGameDataStore, usePlayerStore, useExploreStore } from '../stores/game'
import PixelModal from './pixel/PixelModal.vue'
import PixelButton from './pixel/PixelButton.vue'
import AlchemyExamModal from './AlchemyExamModal.vue'
import PillEffectDetails from './PillEffectDetails.vue'

defineEmits<{ close: [] }>()
type Recipe = Omit<Required<ApiSchema<'AlchemyRecipe'>>, 'materials'> & { materials: Required<ApiSchema<'AlchemyMaterial'>>[] }
const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { inActiveBattle } = useActiveBattle()
const status = ref<ApiSchema<'AlchemyStatus'>>(), recipes = ref<Recipe[]>([]), selected = ref('')
const exam = ref(false), busy = ref(false), error = ref(''), report = ref(''), now = ref(Date.now())
const ranks = [
  ['', '全部'], ['JUNIOR_ALCHEMIST', '初级'], ['INTERMEDIATE_ALCHEMIST', '中级'],
  ['SENIOR_ALCHEMIST', '高级'], ['MASTER_ALCHEMIST', '宗师'], ['GRANDMASTER_ALCHEMIST', '丹圣'],
] as const
const batch = ref(1), stopRequested = ref(false), brewing = ref(false)
const categories: Record<string, string[]> = {
  气血灵力: ['HEAL', 'RESTORE_MP', 'DUAL_RECOVERY'],
  战斗增益: ['ATTACK_BUFF', 'DEFENSE_BUFF', 'SPD_BUFF', 'SHIELD_BUFF', 'BERSERK_BUFF'],
  永久淬体: ['PERMANENT_STAT'],
  破境渡劫: ['BREAKTHROUGH_RATE_BONUS', 'THUNDER_WARD'],
  悟道秘境: ['EXP_BUFF', 'RAID_REVIVE', 'RAID_IMMORTAL_TEA'],
}
const category = ref('全部'), rankFilter = ref(''), rarity = ref(''), keyword = ref(''), craftable = ref(false)
const recipeList = ref<HTMLElement>()
const items = computed(() => new Map(data.bundle?.items.map(i => [i.code, i])))
const item = (code: string) => items.value.get(code)
const stock = computed(() => {
  const totals = new Map<string, number>()
  for (const i of store.player?.items ?? []) {
    if (i.status === 'BAG') totals.set(i.itemCode, (totals.get(i.itemCode) ?? 0) + i.quantity)
  }
  return totals
})
const quantity = (code: string) => stock.value.get(code) ?? 0
const visibleRecipes = computed(() => {
  const query = keyword.value.trim()
  const effects = categories[category.value]
  return recipes.value.filter(r => {
    const output = item(r.outputItemCode)
    return (!effects || effects.includes(output?.useEffect?.type ?? ''))
      && (!rankFilter.value || r.requiredAlchemyRank === rankFilter.value)
      && (!rarity.value || rarityCode(output) === rarity.value)
      && (!query || r.name.includes(query) || r.materials.some(m => item(m.itemCode)?.name.includes(query)))
      && (!craftable.value || !unavailable(r))
  })
})
// A disappearing recipe must never transfer the selected batch to the next entry.
const recipe = computed(() => selected.value
  ? visibleRecipes.value.find(r => r.code === selected.value) : visibleRecipes.value[0])
function selectRecipe(code: string) {
  selected.value = code
  batch.value = 1
  report.value = ''
}
watch([category, rankFilter, rarity, keyword, craftable], () => {
  selectRecipe('')
  if (recipeList.value) recipeList.value.scrollTop = 0
}, { flush: 'sync' })
function clearFilters() {
  category.value = '全部'
  rankFilter.value = rarity.value = keyword.value = ''
  craftable.value = false
}
const hasBonus = computed(() => status.value?.successBonus || status.value?.critBonus || status.value?.feeDiscount)
const certified = computed(() => alchemist(status.value?.alchemyRank))
const next = computed(() => alchemist(status.value?.nextRank))
const eligible = computed(() => (store.player?.realmOrder ?? 0) >= (status.value?.requiredRealmOrder ?? 1))
const cooldown = computed(() => status.value?.cooldownUntil ? Math.max(0, Math.ceil((Date.parse(status.value.cooldownUntil) - now.value) / 1000)) : 0)
const outputItem = computed(() => recipe.value && item(recipe.value.outputItemCode))
const { pill, failed: pillPreviewFailed } = usePillDetails(computed(() => outputItem.value?.breakthroughTier ? outputItem.value.code : undefined))
const sources = computed(() => {
  const bundle = data.bundle
  const result = new Map<string, string[]>()
  if (!bundle) return result
  const drops = new Map(bundle.monsters.map(m => [m.code, m.drops]))
  const regions = bundle.regions.filter(r => r.type === 'OPEN_WORLD').sort((a, b) => a.requiredRealmOrder - b.requiredRealmOrder)
  for (const region of regions) {
    const materials = new Set<string>()
    for (const event of bundle.events.filter(e => e.regionCode === region.code)) {
      const loot = [event.monsterCode, event.alternateMonster?.monsterCode].flatMap(code => code ? drops.get(code) ?? [] : [])
      const choices = event.choices?.flatMap(c => c.rewards?.items ?? [])
      for (const item of [...(event.rewards?.items ?? []), ...(choices ?? []), ...loot]) materials.add(item.itemCode)
    }
    for (const code of materials) result.set(code, [...(result.get(code) ?? []), region.name])
  }
  for (const boss of bundle.bosses) {
    const region = bundle.regions.find(r => r.code === boss.regionCode)
    if (region) for (const d of boss.rewards.drops) result.set(d.itemCode, [...(result.get(d.itemCode) ?? []), region.name])
  }
  for (const dungeon of bundle.soloDungeons) {
    for (const drop of dungeon.rewards.drops) {
      result.set(drop.itemCode, [...(result.get(drop.itemCode) ?? []), dungeon.name])
    }
    for (const drop of dungeon.firstClearMail.items) {
      result.set(drop.itemCode, [...(result.get(drop.itemCode) ?? []), dungeon.name + '首通'])
    }
  }
  return result
})
function unavailable(r: Recipe) {
  const p = store.player
  if (!p) return '取方中…'
  if (inActiveBattle.value) return '战斗中无法开炉'
  if (!r.unlocked) return '需' + alchemist(r.requiredAlchemyRank)?.title
  if (p.realmOrder < r.requiredRealmOrder) return '需达到' + data.bundle?.realms.find(x => x.order === r.requiredRealmOrder)?.name
  if (r.materials.some(m => quantity(m.itemCode) < m.quantity)) return '材料不足'
  if (p.spiritStones < r.spiritStones) return '灵石不足'
  return ''
}
const reason = computed(() => recipe.value ? unavailable(recipe.value) : '请选择丹方')
let timer: ReturnType<typeof setInterval>
onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, 1000); void load() })
onBeforeUnmount(() => { stopRequested.value = true; clearInterval(timer) })
async function load() {
  exam.value = false; busy.value = true; error.value = ''
  try {
    status.value = await api('/alchemy/status')
    now.value = Date.now()
    recipes.value = await api('/alchemy/recipes')
    await store.refresh()
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
// Each attempt still uses the authoritative, single-recipe endpoint. Never retry an ambiguous result.
const capacity = computed(() => {
  const r = recipe.value
  if (!r || !store.player || reason.value) return 0
  return Math.min(...r.materials.map(m => Math.floor(quantity(m.itemCode) / m.quantity)),
    r.spiritStones ? Math.floor(store.player.spiritStones / r.spiritStones) : Infinity)
})
const validBatch = computed(() => Number.isSafeInteger(batch.value) && batch.value > 0 && batch.value <= capacity.value)
async function brew() {
  const r = recipe.value, count = batch.value
  if (!validBatch.value || !certified.value || busy.value || error.value || !r) return
  selected.value = r.code
  busy.value = brewing.value = true
  stopRequested.value = false
  error.value = report.value = ''
  let output = 0
  try {
    for (let i = 1; i <= count && !stopRequested.value && !unavailable(r); i++) {
      const result = await api<ApiSchema<'AlchemyBrewResult'>>('/alchemy/brew', { recipeCode: r.code })
      const message = result.success ? (result.critical ? '丹成双份！' : '开炉得丹 · ') + r.name + ' ×' + result.quantity : '炉火未稳，三材已耗，未扣灵石。修为 +5。'
      journal.log(message)
      output += result.quantity ?? 0
      report.value = count === 1 ? message : `已炼 ${i}/${count} 炉 · 共得${r.name} ×${output}`
      await store.refresh()
    }
  } catch (e) {
    error.value = (e as Error).message
    await store.refresh().catch(() => {})
  } finally {
    busy.value = brewing.value = false
    batch.value = 1
  }
}
</script>

<template>
  <PixelModal scene="炼丹室" title="洞府 · 炼丹炉" :dismissible="!busy" @close="$emit('close')">
    <div class="furnace-head">
    <div class="hearth">
      <img v-if="status" :src="assetUrl('icons/' + (certified?.icon ?? '丹匣.png'))" alt="" />
      <div>
        <strong class="seal">{{ certified?.title ?? '丹道初识' }}</strong>
        <div>灵石 {{ store.player?.spiritStones }}</div>
        <div v-if="status && hasBonus" class="bonuses">
          <span v-if="status.successBonus">成丹 +{{ status.successBonus }}%</span>
          <span v-if="status.critBonus">暴击 +{{ status.critBonus }}%</span>
          <span v-if="status.feeDiscount">费用 −{{ status.feeDiscount }}%</span>
        </div>
      </div>
    </div>
    <div v-if="next" class="exam-entry">
      <PixelButton tone="gold" :disabled="busy || cooldown > 0 || inActiveBattle || !eligible" @click="exam = true">{{ cooldown ? '重考还需 ' + cooldown + ' 秒' : (status?.activeExamId ? '继续' : '参加') + next.title + '考核' }}{{ eligible ? '' : ' · 需' + data.bundle?.realms.find(r => r.order === status?.requiredRealmOrder)?.name }}</PixelButton>
      <small>限时 10 分钟，两类各 5 题。每类至少答对 3 题，总分达到 80 分及格。</small>
    </div>
    </div>
    <div v-if="recipes.length" class="furnace-layout">
      <aside class="ink-plate">
        <div class="recipe-filters">
          <div class="effect-filter" role="group" aria-label="按功效筛选丹方">
            <button v-for="label in ['全部', ...Object.keys(categories)]" :key="label" type="button"
              :aria-pressed="category === label" :disabled="busy" @click="category = label">{{ label }}</button>
          </div>
          <div class="recipe-fields">
            <select v-model="rankFilter" :disabled="busy" aria-label="炼丹师段位">
              <option v-for="[rank, label] in ranks" :key="rank" :value="rank">{{ rank ? label : '全部段位' }}</option>
            </select>
            <select v-model="rarity" :disabled="busy" aria-label="丹药品阶">
              <option value="">全部品阶</option>
              <option v-for="(grade, code) in RARITIES" :key="code" :value="code">{{ grade.name }}</option>
            </select>
          </div>
          <input v-model="keyword" :disabled="busy" type="search" aria-label="按丹名或材料名搜索" placeholder="搜索丹名或材料名" />
          <div class="filter-summary">
            <label><input v-model="craftable" :disabled="busy" type="checkbox" />仅看材料充足可炼</label>
            <button type="button" :disabled="busy" @click="clearFilters">重置</button>
          </div>
        </div>
        <nav ref="recipeList" aria-label="丹方">
          <button v-for="r in visibleRecipes" :key="r.code" :disabled="busy" :aria-pressed="r.code === recipe?.code"
            :style="rarityStyle(item(r.outputItemCode))" @click="selectRecipe(r.code)">
            <img :src="assetUrl('icons/' + item(r.outputItemCode)?.icon)" loading="lazy" alt="" />{{ r.name }}
          </button>
        </nav>
      </aside>
      <section v-if="recipe" class="ink-plate formula">
      <p class="recipe-title">
        <strong>{{ recipe.name }} · {{ alchemist(recipe.requiredAlchemyRank)?.title }}</strong>
        <span>共 {{ visibleRecipes.length }} 张丹方</span>
      </p>
      <p>{{ outputItem?.description }}</p>
      <PillEffectDetails v-if="pill" :pill="pill" />
      <small v-else-if="pillPreviewFailed">暂未取得当前境界药效，以上为丹方说明。</small>
      <div v-for="m in recipe.materials" :key="m.itemCode" class="ingredient">
        <img :src="assetUrl('icons/' + item(m.itemCode)?.icon)" alt="" />{{ item(m.itemCode)?.name }}
        <b :class="{ shortage: quantity(m.itemCode) < m.quantity }">{{ quantity(m.itemCode) }} / {{ m.quantity }}</b>
        <span v-if="quantity(m.itemCode) < m.quantity" class="source">来源：{{ sources.get(m.itemCode)?.join(' / ') || '山下坊市' }}</span>
      </div>
      <p>耗费 {{ recipe.spiritStones }} 灵石 · 成丹 {{ recipe.effectiveSuccessPercent }}% · 双倍 {{ recipe.effectiveCritPercent }}%</p>
      <small v-if="recipe.effectiveSuccessPercent > recipe.successPercent">已含灵脉与阶位加成 +{{ recipe.effectiveSuccessPercent - recipe.successPercent }}%</small>
      <p v-if="report" role="status"><b>{{ report }}</b></p>
      <template v-if="certified">
        <p><small>成丹消耗三材与灵石。失败只耗三材，修为 +5。</small></p>
        <label class="batch-line">炼制炉数
          <input v-model.number="batch" type="number" min="1" step="1" :max="capacity || 1" :disabled="busy || !capacity" />
          <small>可连炼 {{ capacity }} 炉</small>
        </label>
        <PixelButton v-if="brewing && batch > 1" :disabled="stopRequested" @click="stopRequested = true">{{ stopRequested ? '即将停炉' : '本炉后停止' }}</PixelButton>
        <PixelButton v-else tone="gold" :disabled="busy || !validBatch || !!error" @click="brew">{{ busy ? '炉火流转…' : reason || (!validBatch ? '请检查炉数' : '起炉炼丹 · ' + recipe.name) }}</PixelButton>
      </template>
      </section>
      <section v-else class="ink-plate">
        <p v-if="report" role="status"><b>{{ report }}</b></p>
        <p>{{ visibleRecipes.length ? '该方已不可炼，请重新选择丹方。' : '没有符合条件的丹方，请调整筛选条件。' }}</p>
      </section>
    </div>
    <p v-if="error" class="error-text" role="alert">{{ error }} <button @click="load">刷新丹房</button></p>
  </PixelModal>
  <AlchemyExamModal v-if="exam && status?.nextRank" :target-rank="status.nextRank" @close="load" />
</template>
<style scoped>
.furnace-head, .hearth, .recipe-title, .batch-line, .ingredient { display:flex; align-items:center; gap:10px; flex-wrap:wrap }
.furnace-head, .recipe-title { justify-content:space-between }
.hearth img { width:52px }
.hearth span { margin-right:8px; color:var(--stat-buff) }
.exam-entry { text-align:right }
.exam-entry small { display:block; margin-top:3px }
.recipe-filters { display:grid; gap:7px; margin-bottom:8px; font-size:13px }
.effect-filter,.recipe-fields { display:grid; gap:4px; grid-template-columns:repeat(3,minmax(0,1fr)) }
.recipe-fields { grid-template-columns:repeat(2,minmax(0,1fr)) }
.effect-filter button { padding:5px 0; border:1px solid var(--gold-line); white-space:nowrap }
.recipe-filters :is(select,input[type=search]) { min-width:0; width:100%; padding:6px 8px; margin:0; font-size:13px }
.filter-summary,.filter-summary label { display:flex; gap:6px; align-items:center }
.filter-summary { justify-content:space-between }
.filter-summary input { margin:0; accent-color:var(--gold-accent) }
.filter-summary button { color:var(--gold-bright); padding:4px }
nav { max-height:clamp(160px,100dvh - 475px,480px); overflow:auto; display:grid; gap:4px; scrollbar-width:thin }
nav button { display:flex; align-items:center; gap:12px; text-align:left; padding:5px 10px; border-left:2px solid transparent; color:var(--rarity-color) }
nav img, .ingredient img { width:32px; height:32px; image-rendering:auto }
button[aria-pressed=true] { border-color:var(--gold-accent); color:var(--gold-bright); background:#bc964528 }
.formula { display:grid; gap:7px }
.recipe-title strong { font:600 19px var(--font-display); color:var(--gold-bright) }
.recipe-title span, .source { font-size:12px; color:var(--text-secondary) }
.ingredient { padding:4px; border-bottom:1px solid var(--gold-line); gap:4px 10px }
.ingredient b { margin-left:auto; color:#96dbb7 }
.ingredient .shortage { color:#ffad99 }
.source { width:100% }
.batch-line input { width:76px; padding:5px 8px; margin:0 }
@media(max-width:760px) {
  nav { grid-template-columns:repeat(2,minmax(0,1fr)); max-height:128px }
  nav button { gap:5px; padding:4px; font-size:13px }
  nav img { width:27px; height:27px }
  .furnace-layout .ink-plate { padding:10px }
  .exam-entry { text-align:left }
}
</style>
