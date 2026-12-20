<script setup lang="ts">
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { alchemist } from '../utils/sectIdentity'
import { api } from '../api'
import type { ApiSchema } from '../api/contracts'
import { useActiveBattle } from '../composables/useActiveBattle'
import { useGameDataStore, usePlayerStore, useExploreStore } from '../stores/game'
import PixelModal from './pixel/PixelModal.vue'
import PixelButton from './pixel/PixelButton.vue'
import AlchemyExamModal from './AlchemyExamModal.vue'

defineEmits<{ close: [] }>()
type Recipe = Omit<Required<ApiSchema<'AlchemyRecipe'>>, 'materials'> & { materials: Required<ApiSchema<'AlchemyMaterial'>>[] }
const data = useGameDataStore(), store = usePlayerStore(), journal = useExploreStore()
const { inActiveBattle } = useActiveBattle()
const status = ref<ApiSchema<'AlchemyStatus'>>(), recipes = ref<Recipe[]>([]), selected = ref(0)
const exam = ref(false), busy = ref(false), error = ref(''), report = ref(''), now = ref(Date.now())
const recipe = computed(() => recipes.value[selected.value])
const certified = computed(() => alchemist(status.value?.alchemyRank))
const next = computed(() => alchemist(status.value?.nextRank))
const eligible = computed(() => (store.player?.realmOrder ?? 0) >= (status.value?.requiredRealmOrder ?? 1))
const cooldown = computed(() => status.value?.cooldownUntil ? Math.max(0, Math.ceil((Date.parse(status.value.cooldownUntil) - now.value) / 1000)) : 0)
const item = (code: string) => data.bundle?.items.find(i => i.code === code)
const sources = computed(() => {
  const bundle = data.bundle
  const result = new Map<string, string[]>()
  if (!bundle) return result
  const drops = new Map(bundle.monsters.map(m => [m.code, m.drops]))
  const regions = bundle.regions.filter(r => r.type === 'OPEN_WORLD').sort((a, b) => a.requiredRealmOrder - b.requiredRealmOrder)
  for (const region of regions) {
    const materials = new Set<string>()
    for (const event of bundle.events.filter(e => e.regionCode === region.code)) {
      const loot = event.monsterCode ? drops.get(event.monsterCode) : []
      const choices = event.choices?.flatMap(c => c.rewards?.items ?? [])
      for (const item of [...(event.rewards?.items ?? []), ...(choices ?? []), ...(loot ?? [])]) materials.add(item.itemCode)
    }
    for (const code of materials) result.set(code, [...(result.get(code) ?? []), region.name])
  }
  for (const boss of bundle.bosses) {
    const region = bundle.regions.find(r => r.code === boss.regionCode)
    if (region) for (const d of boss.rewards.drops) result.set(d.itemCode, [...(result.get(d.itemCode) ?? []), region.name])
  }
  return result
})
function quantity(code: string) {
  return store.player?.items.reduce((n, i) => i.status === 'BAG' && i.itemCode === code ? n + i.quantity : n, 0) ?? 0
}
const reason = computed(() => {
  const r = recipe.value, p = store.player
  if (!p || !r) return '取方中…'
  if (inActiveBattle.value) return '战斗中无法开炉'
  if (!r.unlocked) return '需' + alchemist(r.requiredAlchemyRank)?.title
  if (p.realmOrder < r.requiredRealmOrder) return '需达到' + data.bundle?.realms.find(x => x.order === r.requiredRealmOrder)?.name
  if (r.materials.some(m => quantity(m.itemCode) < m.quantity)) return '材料不足'
  if (p.spiritStones < r.spiritStones) return '灵石不足'
  return ''
})
let timer: ReturnType<typeof setInterval>
onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, 1000); void load() })
onBeforeUnmount(() => clearInterval(timer))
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
async function brew() {
  const r = recipe.value
  if (reason.value || !certified.value || busy.value || !r) return
  busy.value = true; error.value = report.value = ''
  try {
    const result = await api<ApiSchema<'AlchemyBrewResult'>>('/alchemy/brew', { recipeCode: r.code })
    report.value = result.success ? (result.critical ? '丹成双份！' : '开炉得丹 · ') + r.name + ' ×' + result.quantity : '炉火未稳，三材已耗，未扣灵石。修为 +5。'
    journal.log(report.value)
    await store.refresh()
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
</script>

<template>
  <PixelModal title="洞府 · 炼丹炉" :dismissible="!busy" @close="$emit('close')">
    <div class="hearth">
      <img :src="'/assets/icons/' + (certified?.icon ?? 'icon_alchemy_pillbox.png')" alt="" />
      <div><strong>{{ certified?.title ?? '丹道初识' }}</strong><br />灵石 {{ store.player?.spiritStones }}<br v-if="status?.feeDiscount" /><span v-if="status?.feeDiscount">成丹 +{{ status.successBonus }}% · 暴击 +{{ status.critBonus }}% · 费用 −{{ status.feeDiscount }}%</span></div>
    </div>
    <template v-if="next">
      <PixelButton tone="gold" :disabled="busy || cooldown > 0 || inActiveBattle || !eligible" @click="exam = true">{{ cooldown ? '重考还需 ' + cooldown + ' 秒' : (status?.activeExamId ? '继续' : '参加') + next.title + '考核' }}{{ eligible ? '' : ' · 需' + data.bundle?.realms.find(r => r.order === status?.requiredRealmOrder)?.name }}</PixelButton>
      <small>限时 10 分钟，化学与方程式各 5 题，80 分及格。</small>
    </template>
    <template v-if="recipe">
      <nav aria-label="丹方"><button v-for="(r, i) in recipes" :key="r.code" :disabled="busy" :aria-pressed="i === selected" @click="selected = i; report = ''">
        <img :src="'/assets/icons/' + item(r.outputItemCode)?.icon" alt="" />{{ r.name }}
      </button></nav>
      <p>{{ item(recipe.outputItemCode)?.description }}</p>
      <div v-for="m in recipe.materials" :key="m.itemCode" class="ingredient">
        <img :src="'/assets/icons/' + item(m.itemCode)?.icon" alt="" />{{ item(m.itemCode)?.name }}
        <b :class="{ shortage: quantity(m.itemCode) < m.quantity }">{{ quantity(m.itemCode) }} / {{ m.quantity }}</b>
        <span v-if="quantity(m.itemCode) < m.quantity" class="source">来源：{{ sources.get(m.itemCode)?.join(' / ') || '山下坊市' }}</span>
      </div>
      <p>耗费 {{ recipe.spiritStones }} 灵石 · 成丹 {{ recipe.effectiveSuccessPercent }}% · 双倍 {{ recipe.effectiveCritPercent }}%</p>
      <small v-if="recipe.effectiveSuccessPercent > recipe.successPercent">已含灵脉与阶位加成 +{{ recipe.effectiveSuccessPercent - recipe.successPercent }}%</small>
      <p v-if="report" role="status"><b>{{ report }}</b></p>
      <template v-if="certified">
        <p><small>成丹消耗三材与灵石；失败只耗三材，修为 +5。</small></p>
        <PixelButton tone="gold" :disabled="busy || !!reason || !!error" @click="brew">{{ busy ? '炉火流转…' : reason || '开炉 · ' + recipe.name }}</PixelButton>
      </template>
    </template>
    <p v-if="error" class="error-text" role="alert">{{ error }} <button @click="load">刷新丹房</button></p>
  </PixelModal>
  <AlchemyExamModal v-if="exam && status?.nextRank" :target-rank="status.nextRank" @close="load" />
</template>
<style scoped>
.hearth, .ingredient, nav { display: flex; align-items: center; gap: 10px; }
.hearth { padding: 14px; color: #ffedc2; background: linear-gradient(90deg,#1e1d12ed,transparent), url('/assets/scenes/scene-alchemy-room.webp') center 60% / cover; border: 2px solid #92693c; font-size: 12px; line-height: 2; }
.hearth strong { font-size: 16px; letter-spacing: 2px; }
img { width: 36px; image-rendering: pixelated; }
.hearth img { width: 50px; }
nav { display: grid; grid-template-columns: repeat(auto-fit, minmax(80px, 1fr)); margin: 14px 0; gap: 6px; max-height: 23dvh; overflow-y:auto; }
.ingredient { flex-wrap: wrap; row-gap: 0; }
.source { flex-basis: 100%; padding-left: 46px; font-size: 11px; line-height: 1.6; color: #65502b; }
nav button { flex: 1; font-size: 13px; padding: 6px 0; border: 1px solid #a08753; color: #513819; background: #fff4c966; }
nav img { display: block; margin: 0 auto 4px; }
nav [aria-pressed=true] { background: #244a3b; color: #ffeaac; box-shadow: inset 0 0 0 2px #bd9a58; }
.ingredient { font-size: 14px; border-bottom: 1px dashed #936b3e80; padding: 5px 0; }
.ingredient b { margin-left: auto; color: #24523b; }
.ingredient .shortage { color: #9a3123; }
.pixel-button { width: 100%; margin-top: 8px; }
</style>
