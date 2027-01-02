<script setup lang="ts">
import { readToken } from '../services/authSession'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import type { RankingEntry, RankingResult, RankingType, DuelLog, DuelResult } from '../types'
import { usePlayerStore } from '../stores/game'
import { usePlayerAction } from '../composables/usePlayerAction'
import { actorAvatarPath, assetUrl } from '../utils/assets'
import { hasPlayerDied } from '../services/playerDeath'
import { sectIdentity as sect } from '../utils/sectIdentity'
import PixelModal from './pixel/PixelModal.vue'
import SnapshotReplay from './SnapshotReplay.vue'
import FallenHall from './FallenHall.vue'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'


const store = usePlayerStore()
const fallen = ref(false), totalFallen = ref<number>()
const boards: Record<RankingType, string> = { POWER: '战力榜', REALM: '境界榜', TOWER: '锁妖塔榜', CONTRIBUTION: '镇宗贡献榜' }
const board = ref<RankingType>('POWER')
const peers = ref(false)
const history = ref<DuelLog[]>()
const replay = ref<DuelResult>()
function verdict(r: DuelResult, challengerId = store.player?.id) {
  return r.winnerId == null ? '平局' : (r.winnerId === challengerId ? r.challengerName : r.defenderName) + ' 胜'
}
function duel(targetPlayerId: number) {
  void run(async () => { replay.value = await api<DuelResult>('/duel/challenge', { targetPlayerId }) })
}
function reports() {
  void run(async () => { history.value = await api<DuelLog[]>('/duel/logs') })
}
function choose(type: RankingType, sameRealm = false) {
  peers.value = sameRealm
  fallen.value = false
  if (board.value === type) return
  board.value = type
  result.value = null
  nextRefresh.value = 0
  void refresh()
}
const result = ref<RankingResult | null>(null)
const shown = computed(() => (result.value?.entries ?? []).filter(entry => !peers.value ||
  (entry.realmOrder === store.player?.realmOrder && entry.playerId !== store.player?.id)))
const { busy, error, run } = usePlayerAction()
const now = ref(Date.now()), nextRefresh = ref(0)
const cooldown = computed(() => Math.max(0, Math.ceil((nextRefresh.value - now.value) / 1000)))
const updated = computed(() => result.value && Number.isFinite(Date.parse(result.value.updatedAt))
  ? new Date(result.value.updatedAt).toLocaleString('zh-CN', { hour12: false }) : '尚未更新')
let disposed = false
let timer: ReturnType<typeof setInterval> | undefined
async function refresh() {
  if (disposed || busy.value || hasPlayerDied() || Date.now() < nextRefresh.value) return
  const token = readToken()
  nextRefresh.value = Date.now() + 5000; now.value = Date.now()
  await run(async () => {
    const data = await api<RankingResult>(`/ranking?limit=50&type=${board.value}`)
    if (disposed || hasPlayerDied() || token !== readToken()) return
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
      <div v-if="!fallen" class="ranking-toolbar"><PixelButton :disabled="busy" @click="reports"><img class="swords" :src="assetUrl('icons/hud-duel.svg')" alt="" />演武战报</PixelButton><small>榜单更新：{{ updated }}</small><PixelButton tone="gold" :disabled="busy || cooldown > 0" @click="refresh">{{ busy ? '仙碑传讯中…' : cooldown ? '刷新冷却 ' + cooldown + ' 秒' : '刷新榜单' }}</PixelButton></div>
    </PixelPanel>
    <nav class="ranking-tabs" aria-label="榜单类型">
      <button v-for="(title, type) in boards" :key="type" :disabled="busy" :aria-pressed="!fallen && !peers && board === type" @click="choose(type)">{{ title }}</button>
      <button :aria-pressed="!fallen && peers" :disabled="busy" @click="choose('REALM', true)">同阶切磋</button>
      <button :aria-pressed="fallen" @click="fallen = true">英灵碑<span v-if="totalFallen != null"> · {{ totalFallen }}</span></button>
    </nav>
    <FallenHall v-if="fallen" @total="totalFallen = $event" />
    <template v-else>
    <p v-if="error" class="ranking-error" role="alert"><span>{{ error }}<small v-if="result">下方保留上次成功获取的榜单。</small></span><PixelButton :disabled="busy || cooldown > 0" @click="refresh">{{ cooldown ? cooldown + ' 秒后重试' : '重试' }}</PixelButton></p>
    <PixelPanel class="ranking-list" :aria-busy="busy">
      <p class="ranking-order">{{ peers ? '境界榜前 50 名 · 同阶道友' : boards[board] }} · 切磋不损气血、灵力或精力，每日可发起 20 场。</p>
      <p v-if="busy && !result" class="ranking-state" role="status">正在展开天骄仙榜…</p>
      <p v-else-if="!result" class="ranking-state">{{ error ? '仙碑暂时无应，可重试获取榜单。' : '尚未取得榜单。' }}</p>
      <p v-else-if="!shown.length" class="ranking-state">{{ peers ? '境界榜前 50 名暂无可切磋的同阶道友。' : '仙碑待落名，当前暂无在榜修士。' }}</p>
      <table v-else class="ranking-table"><caption class="ranking-caption">山海天骄榜 · 前 50 位修士</caption><thead><tr><th scope="col">位次</th><th scope="col">名称</th><th scope="col">{{ boards[board] }}</th><th scope="col">宗门 · 身份</th><th scope="col">演武</th></tr></thead><tbody>
        <tr v-for="entry in shown" :key="entry.playerId" :class="{ 'is-me': entry.playerId === store.player?.id }">
          <td class="ranking-rank" :class="'rank-' + entry.rank"><span>第 {{ entry.rank }} 名</span><small v-if="entry.playerId === store.player?.id">我</small></td>
          <td class="ranking-name"><img :src="actorAvatarPath(entry.avatarCode)" alt="" /><strong>{{ entry.daoName }}</strong></td>
          <td class="ranking-exp"><span>{{ entry.realmName }}</span><small>{{ entry.metricLabel }} {{ entry.metricValue.toLocaleString('zh-CN') }}</small></td>
          <td class="ranking-sect">{{ sect(entry) }}</td>
          <td class="duel-cell"><button v-if="entry.playerId !== store.player?.id" class="duel" :disabled="busy" :aria-label="'与' + entry.daoName + '切磋'" @click="duel(entry.playerId)">切磋</button></td>
        </tr>
      </tbody></table>
    </PixelPanel>
    <PixelPanel v-if="result" class="ranking-mine" aria-label="我的位次">
      <template v-if="result.myRank"><strong>我的排名：第 {{ result.myRank.rank }} 名</strong><span>{{ result.myRank.daoName }}</span><span>{{ result.myRank.realmName }} · {{ result.myRank.metricLabel }} {{ result.myRank.metricValue.toLocaleString('zh-CN') }}</span><span>{{ sect(result.myRank) }}</span></template>
      <template v-else><strong>我的排名：暂未入榜</strong><span>{{ store.player?.daoName }} · 静候仙碑更新</span></template>
    </PixelPanel>
    </template>
    <PixelModal v-if="history || replay" :title="replay ? '切磋战报' : '演武战报'" dismissible @close="replay ? replay = undefined : history = undefined">
      <template v-if="replay">
        <p>{{ replay.challengerName }} 对阵 {{ replay.defenderName }}</p>
        <b>{{ verdict(replay, history?.find(r => r.duelId === replay?.duelId)?.challengerId) }} · {{ replay.rounds }} 回合</b>
        <SnapshotReplay :rounds="replay.battleLog" :left="replay.challengerName" :right="replay.defenderName" />
        <PixelButton v-if="history" @click="replay = undefined">返回战报列表</PixelButton>
      </template>
      <template v-else>
        <p>{{ history?.length ? '最近 20 场攻防 · 点击查看回合详情' : '尚无战报，可在榜上选择一位道友切磋。' }}</p>
        <button v-for="r in history" :key="r.duelId" class="report" @click="replay = r">
          <b>{{ r.challengerName }} 对阵 {{ r.defenderName }} · {{ verdict(r, r.challengerId) }}</b>
          <small>{{ new Date(r.createdAt).toLocaleString('zh-CN') }} · {{ r.rounds }} 回合</small>
        </button>
      </template>
    </PixelModal>
  </div>
</template>
<style scoped>
.ranking-tabs { display: grid; grid-template-columns: repeat(auto-fit, minmax(96px, 1fr)); gap: 6px; }
.ranking-tabs button { color: var(--text-primary); background: var(--ink-glass); border: 1px solid var(--gold-line); padding: 12px 4px; font-size: 13px; }
.ranking-tabs [aria-pressed=true] { color: var(--gold-bright); background: var(--ink-glass-strong); border-color: var(--gold-line-active); }
.ranking-page { display: flex; flex-direction: column; gap: 18px; min-width: 0; max-width: 100%; padding: 2px 2px 92px; }
.ranking-banner { padding: 26px; background-position: center; background-size: cover; }
.ranking-banner h1 { font-size: 26px; letter-spacing: 4px; line-height: 1.6; margin: 8px 0; color: #f3d99c; }
.ranking-banner p { color: #e9dfc2; font-size: 13px; line-height: 1.8; }.ranking-banner strong { color: #f2ce77; }
.ranking-toolbar { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 16px; margin-top: 20px; }.ranking-toolbar small { font-size: 11px; line-height: 1.8; color: #d0d7b9; overflow-wrap: anywhere; }
.ranking-toolbar :deep(.pixel-button), .ranking-error :deep(.pixel-button) { font-size: 12px; min-height: 44px; letter-spacing: 1px; max-width: 100%; }
.ranking-mine { padding: 10px 18px; display: flex; flex-wrap: wrap; gap: 10px 18px; color: var(--text-primary); font-size: 14px; line-height: 1.8; border-color: var(--gold-line); background: var(--ink-glass); }
.ranking-mine strong { color: var(--gold-bright); }
.ranking-mine span { overflow-wrap: anywhere; min-width: 0; }
.ranking-list { padding: 20px; min-width: 0; }.ranking-order { font-size: 11px; line-height: 1.8; color: #beccae; margin-bottom: 16px; }.ranking-state { text-align: center; padding: 28px 0; font-size: 13px; line-height: 2; }
.ranking-error { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 12px; border: 1px solid #b06d4c; padding: 14px; color: #f6c7a3; font-size: 12px; line-height: 1.8; }.ranking-error span { min-width: 0; overflow-wrap: anywhere; }.ranking-error small { display: block; }
.ranking-table { width: 100%; table-layout: fixed; border-collapse: collapse; font-size: 12px; text-align: left; }.ranking-caption { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.ranking-table th { color: #d6c597; font-weight: normal; padding: 12px 8px; border-bottom: 2px solid #82754f; }.ranking-table th:first-child { width: 16%; }.ranking-table th:nth-child(2) { width: 22%; }.ranking-table th:nth-child(3) { width: 23%; }
.ranking-table td { padding: 14px 8px; border-bottom: 1px solid #70826477; overflow-wrap: anywhere; line-height: 1.8; }.ranking-table tr.is-me { background: #7b75422b; outline: 1px solid #b19c63; outline-offset: -1px; }
.ranking-name img { width: 28px; height: 28px; object-fit: contain; vertical-align: middle; margin-right: 8px; border: 1px solid #819474; background: #10261f; }.ranking-name strong { font-weight: normal; }.ranking-exp small { display: block; color: #c4c6a3; }
.ranking-rank small { display: block; color: #d8d3ad; }.rank-1 { color: #e2b44c; }.rank-2 { color: #c7d6dc; }.rank-3 { color:#ffb7a6; }
.swords { display:inline; width:24px; margin-right:6px; vertical-align:middle; }
.duel { border:1px solid var(--gold-line); padding:7px; color:var(--gold-bright); background:var(--ink-glass); min-width:44px; }
.duel:hover { background:var(--ink-glass-strong); border-color:var(--gold-line-active); }
.duel:disabled { opacity:.55; }
.report { display:grid; gap:6px; width:100%; padding:14px 4px; text-align:left; font-size:13px; overflow-wrap:anywhere; border-bottom:1px solid #a48a56; }
.report:hover { background:#172127de; }
@media(max-width:699px) {
  .duel-cell { grid-column:1 / -1; } .duel { width:100%; min-height:38px; }
  .ranking-tabs { grid-template-columns: repeat(6, minmax(0, 1fr)); }
  .ranking-tabs button { grid-column: span 2; }
  .ranking-tabs button:nth-last-child(-n+2) { grid-column: span 3; }
  .ranking-page { gap: 14px; }.ranking-banner { padding: 22px 20px; }.ranking-banner h1 { font-size: 23px; letter-spacing: 2px; }.ranking-toolbar { align-items: stretch; }.ranking-toolbar :deep(.pixel-button) { width: 100%; }.ranking-mine { display: grid; gap: 5px; }
  .ranking-table, .ranking-table tbody { display: block; }.ranking-table thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
  .ranking-table tr { display: grid; grid-template-columns: minmax(0, .8fr) minmax(0, 1.2fr); gap: 8px 12px; border: 1px solid #70826499; padding: 12px; margin-top: 12px; min-width: 0; }
  .ranking-table td { display: block; padding: 0; border: 0; min-width: 0; font-size: 12px; }.ranking-rank { grid-column: 1; grid-row: 1; }.ranking-name { grid-column: 2; grid-row: 1; }.ranking-exp { grid-column: 1; grid-row: 2; }.ranking-sect { grid-column: 2; grid-row: 2; }.ranking-name img { display: inline-block; margin-right: 5px; }.ranking-rank small { display: inline; margin-left: 6px; }
}
</style>
