<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import type { RankingEntry, RankingResult } from '../types'
import { usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { battleAsset } from './battle/battleSnapshot'
import { hasPlayerDied } from '../services/playerDeath'
import { sectIdentity as sect } from '../utils/sectIdentity'
import FallenHall from './FallenHall.vue'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'

const store = usePlayerStore()
const fallen = ref(false), totalFallen = ref<number>()
const result = ref<RankingResult | null>(null)
const { busy, error, run } = usePlayerAction()
const now = ref(Date.now()), nextRefresh = ref(0)
const cooldown = computed(() => Math.max(0, Math.ceil((nextRefresh.value - now.value) / 1000)))
const updated = computed(() => result.value && Number.isFinite(Date.parse(result.value.updatedAt))
  ? new Date(result.value.updatedAt).toLocaleString('zh-CN', { hour12: false }) : '尚未更新')
let disposed = false
let timer: ReturnType<typeof setInterval> | undefined
async function refresh() {
  if (disposed || busy.value || hasPlayerDied() || Date.now() < nextRefresh.value) return
  const token = localStorage.getItem('wangchen-token')
  nextRefresh.value = Date.now() + 5000; now.value = Date.now()
  await run(async () => {
    const data = await api<RankingResult>('/ranking?limit=50')
    if (disposed || hasPlayerDied() || token !== localStorage.getItem('wangchen-token')) return
    const validEntry = (entry: RankingEntry) => entry && Number.isSafeInteger(entry.rank) && entry.rank > 0
      && Number.isSafeInteger(entry.playerId) && typeof entry.daoName === 'string' && typeof entry.avatarCode === 'string' && typeof entry.realmName === 'string'
      && Number.isFinite(entry.exp) && typeof entry.sectName === 'string' && typeof entry.sectTitle === 'string'
    if (!data || !Number.isSafeInteger(data.totalPlayers) || data.totalPlayers < 0 || !Array.isArray(data.entries)
      || typeof data.updatedAt !== 'string' || !data.entries.every(validEntry) || (data.myRank !== null && !validEntry(data.myRank))) {
      throw new Error('天骄榜卷宗格式有误，请稍后重试。')
    }
    result.value = data
  })
}
onMounted(() => { timer = setInterval(() => { now.value = Date.now() }, 250); void refresh() })
onBeforeUnmount(() => { disposed = true; clearInterval(timer) })
</script>
<template>
  <div class="ranking-page">
    <PixelPanel class="ranking-banner">
      <span class="eyebrow">山海同修 · 名留仙碑</span><h1>山海天骄榜</h1>
      <p>当前在世修士 <strong>{{ result?.totalPlayers ?? '—' }}</strong> 人 · 前 50 位</p>
      <div v-if="!fallen" class="ranking-toolbar"><small>榜单更新：{{ updated }}</small><PixelButton tone="gold" :disabled="busy || cooldown > 0" @click="refresh">{{ busy ? '仙碑传讯中…' : cooldown ? '刷新冷却 ' + cooldown + ' 秒' : '刷新榜单' }}</PixelButton></div>
    </PixelPanel>
    <nav class="ranking-tabs" aria-label="榜单类型">
      <button :aria-pressed="!fallen" @click="fallen = false">在世天骄</button>
      <button :aria-pressed="fallen" @click="fallen = true">英灵碑（共 {{ totalFallen ?? '—' }} 位）</button>
    </nav>
    <FallenHall v-if="fallen" @total="totalFallen = $event" />
    <template v-else>
    <p v-if="error" class="ranking-error" role="alert"><span>{{ error }}<small v-if="result">下方保留上次成功获取的榜单。</small></span><PixelButton :disabled="busy || cooldown > 0" @click="refresh">{{ cooldown ? cooldown + ' 秒后重试' : '重试' }}</PixelButton></p>
    <PixelPanel v-if="result" class="ranking-mine" aria-label="我的位次">
      <template v-if="result.myRank"><strong>我的排名：第 {{ result.myRank.rank }} 名</strong><span>{{ result.myRank.daoName }}</span><span>{{ result.myRank.realmName }} · {{ result.myRank.exp.toLocaleString('zh-CN') }} 修为</span><span>{{ sect(result.myRank) }}</span></template>
      <template v-else><strong>我的排名：暂未入榜</strong><span>{{ store.player?.daoName }} · 静候仙碑更新</span></template>
    </PixelPanel>
    <PixelPanel class="ranking-list" :aria-busy="busy">
      <p class="ranking-order">依境界、当前修为排序，同等修为先入道者居前。位次以服务器为准。</p>
      <p v-if="busy && !result" class="ranking-state" role="status">正在展开天骄仙榜…</p>
      <p v-else-if="!result" class="ranking-state">{{ error ? '仙碑暂时无应，可重试获取榜单。' : '尚未取得榜单。' }}</p>
      <p v-else-if="!result.entries.length" class="ranking-state">仙碑待落名，当前暂无在榜修士。</p>
      <table v-else class="ranking-table"><caption class="ranking-caption">山海天骄榜 · 前 50 位修士</caption><thead><tr><th scope="col">位次</th><th scope="col">名称</th><th scope="col">修为</th><th scope="col">宗门-身份</th></tr></thead><tbody>
        <tr v-for="entry in result.entries" :key="entry.playerId" :class="{ 'is-me': entry.playerId === store.player?.id }">
          <td class="ranking-rank" :class="'rank-' + entry.rank"><span>第 {{ entry.rank }} 名</span><small v-if="entry.playerId === store.player?.id">我</small></td>
          <td class="ranking-name"><img :src="battleAsset(entry.avatarCode.replace(/^actor_/, 'avatar_') + '.png', 'actors', 'avatar_cultivator_cyan.png')" alt="" /><strong>{{ entry.daoName }}</strong></td>
          <td class="ranking-exp"><span>{{ entry.realmName }}</span><small>{{ entry.exp.toLocaleString('zh-CN') }} 修为</small></td>
          <td class="ranking-sect">{{ sect(entry) }}</td>
        </tr>
      </tbody></table>
    </PixelPanel>
    </template>
  </div>
</template>
<style scoped>
.ranking-tabs { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 6px; }
.ranking-tabs button { color: #c4cdae; background: #162b26; border: 1px solid #506554; padding: 12px 4px; font-size: 13px; }
.ranking-tabs [aria-pressed=true] { color: #ffdf94; background: #354939; border-color: #c19e56; box-shadow: inset 0 -3px #ae904f; }
.ranking-page { display: flex; flex-direction: column; gap: 18px; min-width: 0; max-width: 100%; padding: 2px; }
.ranking-banner { padding: 26px; background: linear-gradient(90deg, #071b18ed, #14271b88), url('/assets/scenes/scene-ranking-hall.webp') center / cover; }
.ranking-banner h1 { font-size: 26px; letter-spacing: 4px; line-height: 1.6; margin: 8px 0; color: #f3d99c; }
.ranking-banner p { color: #e9dfc2; font-size: 13px; line-height: 1.8; }.ranking-banner strong { color: #f2ce77; }
.ranking-toolbar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 16px; margin-top: 20px; }.ranking-toolbar small { font-size: 11px; line-height: 1.8; color: #d0d7b9; overflow-wrap: anywhere; }
.ranking-toolbar :deep(.pixel-button), .ranking-error :deep(.pixel-button) { font-size: 12px; min-height: 44px; letter-spacing: 1px; max-width: 100%; }
.ranking-mine { padding: 20px; display: flex; flex-wrap: wrap; gap: 10px 18px; color: #ded3b1; font-size: 12px; line-height: 1.8; border-color: #b69d5c; background: #233d30; }.ranking-mine strong { color: #f1d491; }.ranking-mine span { overflow-wrap: anywhere; min-width: 0; }
.ranking-list { padding: 20px; min-width: 0; }.ranking-order { font-size: 11px; line-height: 1.8; color: #beccae; margin-bottom: 16px; }.ranking-state { text-align: center; padding: 28px 0; font-size: 13px; line-height: 2; }
.ranking-error { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; border: 1px solid #b06d4c; padding: 14px; color: #f6c7a3; font-size: 12px; line-height: 1.8; }.ranking-error span { min-width: 0; overflow-wrap: anywhere; }.ranking-error small { display: block; }
.ranking-table { width: 100%; table-layout: fixed; border-collapse: collapse; font-size: 12px; text-align: left; }.ranking-caption { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.ranking-table th { color: #d6c597; font-weight: normal; padding: 12px 8px; border-bottom: 2px solid #82754f; }.ranking-table th:first-child { width: 16%; }.ranking-table th:nth-child(2) { width: 29%; }.ranking-table th:nth-child(3) { width: 25%; }
.ranking-table td { padding: 14px 8px; border-bottom: 1px solid #70826477; overflow-wrap: anywhere; line-height: 1.8; }.ranking-table tr.is-me { background: #7b75422b; outline: 1px solid #b19c63; outline-offset: -1px; }
.ranking-name img { width: 28px; height: 28px; object-fit: contain; vertical-align: middle; margin-right: 8px; border: 1px solid #819474; background: #10261f; }.ranking-name strong { font-weight: normal; }.ranking-exp small { display: block; color: #c4c6a3; }
.ranking-rank small { display: block; color: #d8d3ad; }.rank-1 { color: #e2b44c; }.rank-2 { color: #c7d6dc; }.rank-3 { color: #c78a5b; }
@media(max-width:699px) {
  .ranking-page { gap: 14px; }.ranking-banner { padding: 22px 20px; }.ranking-banner h1 { font-size: 23px; letter-spacing: 2px; }.ranking-toolbar { align-items: stretch; }.ranking-toolbar :deep(.pixel-button) { width: 100%; }.ranking-mine { display: grid; gap: 5px; }
  .ranking-table, .ranking-table tbody { display: block; }.ranking-table thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
  .ranking-table tr { display: grid; grid-template-columns: minmax(0, .8fr) minmax(0, 1.2fr); gap: 8px 12px; border: 1px solid #70826499; padding: 12px; margin-top: 12px; min-width: 0; }
  .ranking-table td { display: block; padding: 0; border: 0; min-width: 0; font-size: 12px; }.ranking-rank { grid-column: 1; grid-row: 1; }.ranking-name { grid-column: 2; grid-row: 1; }.ranking-exp { grid-column: 1; grid-row: 2; }.ranking-sect { grid-column: 2; grid-row: 2; }.ranking-name img { display: inline-block; margin-right: 5px; }.ranking-rank small { display: inline; margin-left: 6px; }
}
</style>
