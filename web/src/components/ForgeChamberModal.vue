<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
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
const cost = computed(() => washing.value ? lock.value == null ? item.value?.reforge : item.value?.lockedReforge : item.value?.next?.cost)
const short = computed(() => !info.value || !cost.value || (cost.value.spiritStones ?? 0) > info.value.spiritStones ||
  Object.entries(cost.value.materials ?? {}).some(([k, n]) => (info.value?.materials[k] ?? 0) < n))
const blocked = computed(() => busy.value || !!error.value || inActiveBattle.value || !!player.player?.activeTribulation)
const effects = ['vfx_forge_hammer_strike', 'vfx_forge_success_aura', 'vfx_forge_fail_smoke', 'vfx_reforge_stars']
function choose(i: Item) {
  selected.value = i.itemId; lock.value = undefined; washing.value = !!i.pendingAffixes.length
  message.value = washing.value ? '上次洗练的词条还在，请择一保留。' : '地火正旺，此兵可再进一步！'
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
onMounted(() => { for (const name of effects) new Image().src = '/assets/vfx/' + name + '.png'; void refresh() })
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
  <PixelModal title="洞府器房" :dismissible="!busy" @close="$emit('close')">
    <div class="foundry">
      <header><img src="/assets/npcs/npc_fire_forger.png" alt="" /><div><b>赤炎铸师 · 炎无极</b><p role="status">{{ message }}</p></div>
        <img v-if="fx" :key="fx + frame" class="spark" :src="'/assets/vfx/' + fx + '.png'" alt="" @animationend="fx = ''" />
      </header>
      <p v-if="error" class="error-text" role="alert">{{ error }} <button :disabled="busy" @click="refresh">重新同步</button></p>
      <p v-if="!info && busy">正在开炉…</p><p v-else-if="info && !item">暂无可淬炼法器，历练或坊市可得。</p>
      <div v-if="info && item" class="workbench">
        <aside aria-label="可淬炼法器">
          <button v-for="i in info.items" :key="i.itemId" :aria-pressed="selected === i.itemId" :disabled="busy" @click="choose(i)">
            <span><img :src="'/assets/icons/' + config(i.itemCode)?.icon" alt="" /><EnhanceBadge :level="i.enhanceLevel" /></span>
            <span>{{ i.name }}<small>{{ i.status === 'EQUIPPED' ? '在身' : '袋中' }} · +{{ i.enhanceLevel }} {{ i.pendingAffixes.length ? '待确认' : '' }}</small></span>
          </button>
        </aside>
        <section>
          <h3>{{ rarityLabel(config(item.itemCode)) }} · {{ item.name }} +{{ item.enhanceLevel }}</h3>
          <nav><button :aria-pressed="!washing" :disabled="busy || !!item.pendingAffixes.length" @click="washing = false">淬炼强化</button><button :aria-pressed="washing" :disabled="busy" @click="washing = true">词条洗练</button></nav>
          <template v-if="!washing">
            <div v-for="(v, k) in item.stats" :key="k" class="stat"><span>{{ statName(String(k)) }}</span><strong>{{ v }} <template v-if="item.next">→ {{ item.next.stats[k] }}</template></strong></div>
            <p v-for="a in item.affixes" :key="a.code">{{ a.name }} · {{ statName(a.stat) }} +{{ a.value }}</p>
            <template v-if="item.next">
              <p>成功率 <b>{{ item.next.successRate }}%</b>　含炉火祝福 +{{ item.enhanceBlessing }}%</p>
              <small>失败不碎装、不掉级。{{ item.next.blessingGain ? '失败祝福 +' + item.next.blessingGain + '%' : '本次必成' }}</small>
              <p v-if="item.next.unlockSlot">升至 +6 自动解锁第二词条</p>
            </template><p v-else>神兵已成，淬炼满级！</p>
          </template>
          <template v-else>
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
            <div v-for="(n, key) in cost.materials" :key="key" class="stat"><span><img :src="'/assets/icons/' + config(String(key))?.icon" alt="" />{{ config(String(key))?.name }}</span><b :class="{low: info.materials[key] < n}">{{ info.materials[key] }} / {{ n }}</b></div>
            <PixelButton tone="gold" :disabled="blocked || short" @click="forge()">{{ busy ? '炉火流转…' : short ? '灵石或材料不足' : washing ? '洗练并预览' : '淬炼至 +' + item.next?.targetLevel }}</PixelButton>
          </footer>
        </section>
      </div>
    </div>
  </PixelModal>
</template>
<style scoped>
:global(.modal-wrap:has(.foundry)) { max-width:760px }
.foundry { color:#4a341a; font-size:13px; line-height:1.6; overflow-wrap:anywhere }
header { position:relative; display:flex; align-items:center; gap:6px; background:linear-gradient(90deg,#201510e8,#441901b0 55%,transparent),url('/assets/scenes/scene-forge-chamber.webp') center 58% / cover; color:#ffedba; border:2px solid #a67135; text-shadow:1px 2px #271204; overflow:hidden }
header img { width:100px; align-self:end } header b { font-size:16px; color:#ffc569 } header div { position:relative; z-index:1; padding:7px }
p,h3 { margin:6px 0 } img { image-rendering:pixelated }
.spark { position:absolute; right:3%; width:140px; top:50%; mix-blend-mode:screen; animation:burst .88s both }
@keyframes burst { from { transform:translateY(-50%) scale(.35) } 35% { transform:translateY(-50%) scale(1.2) } to { transform:translateY(-50%); opacity:0 } }
@media(prefers-reduced-motion:reduce) { .spark { display:none } }
.workbench { display:grid; grid-template-columns:minmax(140px, 33%) minmax(0,1fr); gap:14px; margin-top:12px }
aside { display:flex; flex-direction:column; gap:5px; overflow:auto; max-height:402px; padding:2px }
aside button, nav button, .affixes button { background:#ffefbd73; color:#49331c; padding:6px; border:1px solid #ac8241; font:inherit }
aside button { display:flex; align-items:center; gap:8px; text-align:left } aside img { width:36px }
.foundry aside small { display:block; margin-top:2px; line-height:1.45; color:inherit }
[aria-pressed=true] { background:#24483c!important; color:#ffe7a7!important; box-shadow:inset 0 0 0 1px #ecc37f }
nav,.stat,.stat span { display:flex; align-items:center; gap:5px } nav button { flex:1 } nav { margin-bottom:10px }
.stat { justify-content:space-between; border-bottom:1px dashed #936b3e80; padding:4px 0 } .stat img { width:24px }
.stat b,.stat strong { color:#23563e } .stat b.low { color:#98301c }
.affixes { display:flex; gap:6px } .affixes div { flex:1; background:#a96f2020; padding:8px } .affixes button { padding:2px 6px }
footer { margin-top:10px; border-top:2px solid #a67c3c } footer .pixel-button { margin-top:10px; width:100% }
@media(max-width:620px) { .workbench { grid-template-columns:minmax(0,1fr); gap:4px } aside { flex-direction:row } aside button { flex:none } header img { width:72px } .spark { right:0 } }
</style>
