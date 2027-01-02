<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { assetUrl, vfxAsset } from '../utils/assets'
import { preloadAsset } from '../utils/assetFallback'
import { api } from '../api'
import { usePlayerStore, useGameDataStore, useExploreStore } from '../stores/game'
import { useActiveBattle } from '../composables/useActiveBattle'
import { statName } from '../utils/gameplay'
import { rarityLabel } from '../utils/rarity'
import type { Row } from './social/panel'
import PixelModal from './pixel/PixelModal.vue'
import PixelButton from './pixel/PixelButton.vue'
import EnhanceBadge from './EnhanceBadge.vue'

const props = defineProps<{ itemId: number }>()
defineEmits<{ close: [] }>()
type Item = Omit<Row<'ForgeItem'>, 'next' | 'affixes' | 'pendingAffixes'> & {
  next: Row<'ForgePreview'> | null; affixes: Row<'ForgeAffix'>[]; pendingAffixes: Row<'ForgeAffix'>[]
}
type Info = Omit<Row<'ForgeInfo'>, 'items'> & { items: Item[] }
const data = useGameDataStore(), player = usePlayerStore(), journal = useExploreStore()
const { inActiveBattle } = useActiveBattle()
const info = ref<Info>(), selected = ref(props.itemId), washing = ref(false), lock = ref<number>()
const busy = ref(false), error = ref(''), message = ref('地火正旺，选一件法器入炉吧。'), fx = ref(''), frame = ref(0)
const config = (code: string) => data.bundle?.items.find(i => i.code === code)
const item = computed(() => info.value?.items.find(i => i.itemId === selected.value))
const infusion = computed(() => {
  const target = item.value?.next?.targetLevel
  return target === 10 ? '器灵初醒' : target === 11 ? '器灵通玄' : target === 12 ? '仙兵证道' : ''
})
const cost = computed(() => washing.value ? lock.value == null ? item.value?.reforge : item.value?.lockedReforge : item.value?.next?.cost)
const short = computed(() => !info.value || !cost.value || (cost.value.spiritStones ?? 0) > info.value.spiritStones ||
  Object.entries(cost.value.materials ?? {}).some(([k, n]) => (info.value?.materials[k] ?? 0) < n))
const blocked = computed(() => busy.value || !!error.value || inActiveBattle.value || !!player.player?.activeTribulation)
const effects = ['vfx_forge_hammer_strike', 'vfx_forge_success_aura', 'vfx_forge_fail_smoke', 'vfx_reforge_stars']
function choose(i: Item) {
  selected.value = i.itemId
  lock.value = undefined
  if (i.pendingAffixes.length) washing.value = true
  message.value = i.pendingAffixes.length ? '上次洗练的词条还在，请择一保留。' : '地火正旺，此兵可再进一步！'
  fx.value = ''
}
async function load() {
  const result = await api<Info>('/forge/info')
  info.value = result
  if (!item.value && result.items.length) choose(result.items.find(i => i.pendingAffixes.length) ?? result.items[0])
  if (item.value?.pendingAffixes.length) washing.value = true
}
async function refresh() {
  error.value = ''; busy.value = true
  try { await Promise.all([load(), player.refresh()]) } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
onMounted(() => {
  for (const name of effects) void preloadAsset(vfxAsset(name))
  void refresh()
})
async function forge(accept?: boolean) {
  if (blocked.value || !item.value || (accept == null && short.value)) return
  const itemId = item.value.itemId
  busy.value = true; frame.value++
  try {
    fx.value = accept != null ? '' : washing.value ? effects[3] : effects[0]
    const [result] = await Promise.all([
      accept != null ? api<Row<'ForgeResult'>>('/forge/reforge/confirm', { itemId, accept })
        : washing.value ? api<Row<'ForgeResult'>>('/forge/reforge', { itemId, lockIndex: lock.value })
        : api<Row<'ForgeResult'>>('/forge/enhance', { itemId }),
      new Promise(resolve => setTimeout(resolve, accept != null ? 0 : 300)),
    ])
    if (!washing.value) fx.value = result.success ? effects[1] : effects[2]
    message.value = result.message; journal.log(item.value.name + ' +' + result.enhanceLevel + ' · ' + result.message)
    lock.value = undefined
    await Promise.all([load(), player.refresh()])
  } catch (e) { error.value = (e as Error).message; fx.value = '' }
  finally { busy.value = false }
}
</script>
<template>
  <PixelModal scene="洞府器房" title="洞府器房" :dismissible="!busy" @close="$emit('close')">
    <div class="foundry">
      <header><img :src="assetUrl('npcs/炎无极.png')" alt="" /><div><b>赤炎铸师 · 炎无极</b><p role="status">{{ message }}</p></div>
        <img v-if="fx" :key="fx + frame" class="spark" :src="vfxAsset(fx)" alt="" @animationend="fx = ''" />
      </header>
      <p v-if="error" class="error-text" role="alert">{{ error }} <button :disabled="busy" @click="refresh">重新同步</button></p>
      <nav v-if="item" aria-label="器房工序">
        <button :aria-pressed="!washing" :disabled="busy || !!item.pendingAffixes.length" @click="washing = false">法器强化</button>
        <button :aria-pressed="washing" :disabled="busy" @click="washing = true">锻造法器 · 词条洗练</button>
      </nav>
      <ul v-if="info" class="forge-stock" aria-label="锻造材料库存">
        <li v-for="(quantity, code) in info.materials" :key="code" :class="{ needed: cost?.materials?.[code] }">
          <img :src="assetUrl('icons/' + config(String(code))?.icon)" alt="" width="20" height="20" />
          <span>{{ config(String(code))?.name }}</span><b>{{ quantity }}</b>
        </li>
      </ul>
      <p v-if="!info && busy">正在开炉…</p><p v-else-if="info && !item">暂无可淬炼法器，历练或坊市可得。</p>
      <div v-if="info && item" class="workbench">
        <aside class="ink-plate" aria-label="可淬炼法器">
          <button v-for="i in info.items" :key="i.itemId" :aria-pressed="selected === i.itemId" :disabled="busy" @click="choose(i)">
            <span><img :src="assetUrl('icons/' + config(i.itemCode)?.icon)" alt="" /><EnhanceBadge :level="i.enhanceLevel" /></span>
            <span>{{ i.name }}<small>{{ i.status === 'EQUIPPED' ? '在身' : '袋中' }} · +{{ i.enhanceLevel }} {{ i.pendingAffixes.length ? '待确认' : '' }}</small></span>
          </button>
        </aside>
        <section class="ink-plate">
          <h3>{{ rarityLabel(config(item.itemCode)) }} · {{ item.name }} +{{ item.enhanceLevel }}</h3>
          <template v-if="!washing">
            <p v-if="infusion" class="infusion">器灵注灵 · +{{ item.next?.targetLevel }} {{ infusion }}</p>
            <div v-for="(v, k) in item.stats" :key="k" class="stat"><span>{{ statName(String(k)) }}</span><strong>{{ v }} <template v-if="item.next">→ {{ item.next.stats[k] }}</template></strong></div>
            <p v-for="a in item.affixes" :key="a.code">{{ a.name }} · {{ statName(a.stat) }} +{{ a.value }}</p>
            <template v-if="item.next">
              <progress :value="item.next.successRate" max="100" aria-label="淬炼成功率"></progress>
              <p>成功率 <b>{{ item.next.successRate }}%</b>　含炉火祝福 +{{ item.enhanceBlessing }}%</p>
              <small>失败不碎装、不掉级。{{ item.next.blessingGain ? '失败祝福 +' + item.next.blessingGain + '%' : '本次必成' }}</small>
              <p v-if="item.next.unlockSlot">升至 +6 自动解锁第二词条</p>
            </template><p v-else class="infusion">器灵注灵 · +12 仙兵证道，已达满级</p>
          </template>
          <template v-else>
            <ul class="affix-range" v-if="config(item.itemCode)?.affixPool?.length">
              <li v-for="stat in config(item.itemCode)?.affixPool" :key="stat.code">{{ stat.name }} · {{ stat.min }}～{{ stat.max }}</li>
            </ul>
            <div class="affixes">
              <div><b>原词条</b><p v-for="(a, i) in item.affixes" :key="a.code">{{ a.name }} · {{ statName(a.stat) }} +{{ a.value }}
                <button v-if="item.affixes.length === 2 && !item.pendingAffixes.length" :aria-pressed="lock === i" :disabled="busy" @click="lock = lock === i ? undefined : i">{{ lock === i ? '已锁定' : '锁定' }}</button></p><small v-if="!item.affixes.length">词条尚未记录</small></div>
              <div v-if="item.pendingAffixes.length"><b>新词条</b><p v-for="a in item.pendingAffixes" :key="a.code">{{ a.name }} · {{ statName(a.stat) }} +{{ a.value }}</p></div>
            </div>
            <template v-if="item.pendingAffixes.length">
              <p>洗练费用已扣，关闭后仍可回来确认。</p>
              <div class="dialog-actions"><PixelButton :disabled="blocked" @click="forge(false)">保留原词条</PixelButton><PixelButton tone="gold" :disabled="blocked" @click="forge(true)">替换新词条</PixelButton></div>
            </template>
            <p v-else>洗练立即扣费，预览后可选择保留。{{ item.affixes.length === 2 ? '锁定一条额外消耗洗练灵石 ×1。' : '地品、天品 +6 解锁双词条。' }}</p>
          </template>
          <footer v-if="cost && !item.pendingAffixes.length">
            <div class="stat"><span>灵石</span><b :class="{low: info.spiritStones < (cost.spiritStones ?? 0)}">{{ info.spiritStones }} / {{ cost.spiritStones }}</b></div>
            <div v-for="(n, key) in cost.materials" :key="key" class="stat"><span><img :src="assetUrl('icons/' + config(String(key))?.icon)" alt="" />{{ config(String(key))?.name }}</span><b :class="{low: info.materials[key] < n}">{{ info.materials[key] }} / {{ n }}</b></div>
            <PixelButton tone="gold" :disabled="blocked || short" @click="forge()">{{ busy ? '炉火流转…' : short ? '灵石或材料不足' : washing ? '开炉锻造 · 洗练并预览' : (infusion ? '注灵至 +' : '淬炼强化至 +') + item.next?.targetLevel }}</PixelButton>
          </footer>
        </section>
      </div>
    </div>
  </PixelModal>
</template>
<style scoped>
.foundry header,.forge-stock,.forge-stock li,aside button,nav,.stat,.stat span,.affixes { display:flex; align-items:center; gap:8px }
.foundry header { position:relative }
header img { width:58px; image-rendering:auto }
header .spark { image-rendering:pixelated; position:absolute; right:10%; width:90px; pointer-events:none; animation:forge-spark 1.2s ease-out }
@keyframes forge-spark { to { transform:scale(1.3); opacity:0 } }
nav { margin:10px 0 }
nav button,.affixes button { padding:7px 12px; border:1px solid var(--gold-line); background:var(--ink-glass) }
button[aria-pressed=true] { border-color:var(--gold-accent); color:var(--gold-bright); background:#b49c5433 }
.forge-stock { flex-wrap:wrap; font-size:12px }
.forge-stock li,.affix-range li { border:1px solid var(--gold-line); background:var(--ink-glass); padding:3px 6px }
.forge-stock .needed { border-color:var(--gold-line-active) }
aside { display:flex; flex-direction:column; max-height:54dvh; overflow:auto; gap:6px }
aside button { text-align:left; padding:8px; border-left:2px solid transparent }
aside small { display:block }
aside img { width:36px }
.stat { justify-content:space-between; margin:6px 0; border-bottom:1px solid var(--gold-line); padding-bottom:4px }
.stat img { width:26px }
h3,.infusion { color:var(--gold-bright); margin-bottom:10px }
.low { color:#ffad99 }
progress,footer .pixel-button { width:100%; margin-top:10px }
.affix-range { display:flex; flex-wrap:wrap; gap:5px; font-size:12px }
.affixes { align-items:flex-start; margin-block:10px }
.affixes div { flex:1; min-width:0 }
.affixes button { padding:2px 6px }
@media(max-width:760px) { aside { flex-direction:row } aside button { flex:none } }
</style>
