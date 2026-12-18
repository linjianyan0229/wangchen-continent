<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { api, ApiError } from '../api'
import type { FallenEntry, FallenRanking, TributeResult } from '../types'
import { roots } from '../utils/spiritRoots'
import { sectIdentity } from '../utils/sectIdentity'
import { battleAsset } from './battle/battleSnapshot'
import PixelPanel from './pixel/PixelPanel.vue'

const emit = defineEmits<{ total: [count: number] }>()
const sort = ref<'LATEST' | 'REALM'>('LATEST'), result = ref<FallenRanking>()
const busy = ref(false), message = ref(''), error = ref('')
const pages = computed(() => result.value ? Math.ceil(result.value.totalFallen / result.value.pageSize) : 1)
const clock = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai', dateStyle: 'short', timeStyle: 'short' })
async function load(page = 1, order = sort.value) {
  if (busy.value) return
  busy.value = true; message.value = error.value = ''
  try {
    const data = await api<FallenRanking>(`/ranking/fallen?sort=${order}&page=${page}&pageSize=20`)
    result.value = data; sort.value = order; emit('total', data.totalFallen)
  } catch (e) { error.value = (e as Error).message }
  finally { busy.value = false }
}
async function tribute(entry: FallenEntry) {
  if (busy.value || entry.tributedToday) return
  busy.value = true; message.value = error.value = ''
  try {
    const data = await api<TributeResult>(`/ranking/fallen/${entry.id}/tribute`, {})
    entry.tributeCount = data.tributeCount
    entry.tributedToday = data.tributedToday
    message.value = data.message
  } catch (e) {
    if (e instanceof ApiError && e.status === 409) {
      busy.value = false
      await load(result.value?.page)
    }
    error.value = (e as Error).message
  } finally { busy.value = false }
}
onMounted(() => load())
</script>

<template>
  <PixelPanel class="hall" :aria-busy="busy">
    <nav aria-label="碑文排序">
      <button :disabled="busy" :aria-pressed="sort === 'LATEST'" @click="load(1, 'LATEST')">近期陨落</button>
      <button :disabled="busy" :aria-pressed="sort === 'REALM'" @click="load(1, 'REALM')">生前境界</button>
      <button :disabled="busy" @click="load(result?.page)">刷新碑文</button>
    </nav>
    <p class="foreword">问道长生，生死一念。凡身死道消者，皆刻名于此碑，供后世道友敬香缅怀。</p>
    <p v-if="message" role="status">{{ message }}</p>
    <p v-if="error" role="alert">{{ error }}</p>
    <p v-if="!result && busy">正在拓印碑文…</p>
    <p v-else-if="result?.totalFallen === 0">山海安澜，至今尚无道友身陨于此碑。</p>
    <article v-for="entry in result?.entries" :key="entry.id">
      <img :src="battleAsset(entry.avatarCode.replace(/^actor_/, 'avatar_') + '.png', 'actors', 'avatar_cultivator_cyan.png')" alt="" />
      <div class="fallen-identity"><strong>{{ entry.daoName }}</strong> <span>{{ roots[entry.spiritRoot] ?? entry.spiritRoot }}灵根</span>
        <div>{{ entry.realmName }} · {{ sectIdentity(entry) }}</div>
      </div>
      <div class="epitaph">
        <span>{{ entry.causeType === 'BATTLE' ? '于【' + entry.regionName + '】不敌【' + entry.causeName + '】而陨' : '渡【' + entry.causeName + '】时形神俱灭' }}</span>
        <time :datetime="entry.diedAt">{{ clock.format(new Date(entry.diedAt)) }}</time>
      </div>
      <button :disabled="busy || entry.tributedToday" @click="tribute(entry)">{{ entry.tributedToday ? '今日已敬' : '敬香' }} · {{ entry.tributeCount }}</button>
    </article>
    <footer v-if="result && pages > 1">
      <button :disabled="busy || result.page <= 1" @click="load(result.page - 1)">上一页</button>
      {{ result.page }} / {{ pages }}
      <button :disabled="busy || result.page >= pages" @click="load(result.page + 1)">下一页</button>
    </footer>
  </PixelPanel>
</template>

<style scoped>
.hall { min-width: 0; padding: 16px; background: #192d2c; color: #d0d4c1; font-size: 12px; line-height: 1.8; overflow-wrap: anywhere; }
nav, footer { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
nav button:last-child { margin-left: auto; }
button { padding: 8px 10px; color: #d2d5bd; background: #233936; border: 1px solid #798678; font-size: 12px; }
button[aria-pressed=true], article button { color: #ebd195; background: #443b29; border-color: #ae915b; }
button:disabled { color: #abb3a8; border-color: #617067; background: #263534; }
p { padding: 12px 0; }
.foreword { color: #b7bcab; }
[role=status], [role=alert] { position: sticky; top: 0; z-index: 1; background: #374538; color: #ffdd93; padding: 8px 12px; border-left: 3px solid #bf9e59; }
[role=alert] { color: #fdb499; }
article { display: grid; grid-template-columns: 40px minmax(0, 1fr) minmax(0, 1.15fr) auto; align-items: center; gap: 10px; padding: 10px 0; border-top: 1px solid #63716880; }
article img { width: 40px; height: 40px; image-rendering: pixelated; filter: grayscale(.85) brightness(.92); outline: 1px solid #a48b59; }
article button { max-width: 120px; }
strong { color: #e2cf9d; font-size: 14px; }
.fallen-identity span { padding: 2px 5px; color: #c1dcca; background: #344e48; font-size: 11px; }
time { display: block; color: #abb7a6; font-size: 11px; }
footer { margin-top: 14px; justify-content: center; gap: 12px; }
@media(max-width: 699px) {
  .hall { padding: 12px; }
  article { grid-template-columns: 40px minmax(0, 1fr); gap: 8px; }
  .epitaph { grid-column: 1 / -1; display: contents; }
  article button { grid-column: 2; grid-row: 3; justify-self: end; }
  .epitaph time { grid-column: 1 / -1; grid-row: 3; padding-right: 122px; }
  .epitaph span { grid-column: 1 / -1; }
  nav button { padding: 8px 6px; }
}
</style>
