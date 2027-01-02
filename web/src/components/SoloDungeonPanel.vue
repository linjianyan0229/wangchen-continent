<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import { usePlayerAction } from '../composables/usePlayerAction'
import { useActiveBattle } from '../composables/useActiveBattle'
import { useGameDataStore, usePlayerStore } from '../stores/game'
import type { SoloDungeonLog, SoloDungeonResult, SoloDungeonReward, SoloDungeonStatus } from '../types'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'
import PixelPanel from './pixel/PixelPanel.vue'
import SnapshotReplay from './SnapshotReplay.vue'
import SoloDungeonCard from './SoloDungeonCard.vue'

const data = useGameDataStore(), player = usePlayerStore()
const { busy, error, notice, run } = usePlayerAction()
const { inActiveBattle } = useActiveBattle()
const statuses = ref<SoloDungeonStatus[]>([])
const selected = ref('')
const current = computed(() => statuses.value.find(s => s.dungeon.code === selected.value) ?? statuses.value[0])
const logs = ref<SoloDungeonLog[]>([])
const result = ref<SoloDungeonResult>()
const waveIndex = ref(0), cooldown = ref(0)
const wave = computed(() => result.value?.waves[waveIndex.value])
const dungeonNames = computed(() => new Map(statuses.value.map(({ dungeon }) => [dungeon.code, dungeon.name])))
const itemNames = computed(() => new Map(data.bundle?.items.map(item => [item.code, item.name])))
const realmNames = computed(() => new Map(data.bundle?.realms.map(realm => [realm.order, realm.name])))
const unlocked = ({ dungeon }: SoloDungeonStatus) => (player.player?.realmOrder ?? 0) >= dungeon.requiredRealmOrder
const bagPasses = computed(() => {
  const totals = new Map<string, number>()
  for (const item of player.player?.items ?? []) {
    if (item.status === 'BAG' && item.category === 'TOKEN')
      totals.set(item.itemCode, (totals.get(item.itemCode) ?? 0) + item.quantity)
  }
  return totals
})
const passOwned = ({ dungeon, progress }: SoloDungeonStatus) =>
  player.player ? bagPasses.value.get(dungeon.extraPassItemCode) ?? 0 : progress.passOwned
const inBattle = computed(() => !!player.player?.activeTribulation || inActiveBattle.value)
const canPlay = (status: SoloDungeonStatus) => unlocked(status) && status.progress.dailyAttempts < status.progress.dailyLimit && !busy.value && !cooldown.value && !inBattle.value
const canAdd = (status: SoloDungeonStatus) => !busy.value && !inBattle.value && unlocked(status)
  && passOwned(status) > 0 && status.progress.dailyExtra < status.dungeon.dailyExtraLimit
const rewardText = (reward: SoloDungeonReward) => [
  '修为 +' + reward.exp.toLocaleString(), '灵石 +' + reward.spiritStones.toLocaleString(),
  ...reward.items.map(drop => (itemNames.value.get(drop.itemCode) ?? drop.itemCode) + ' ×' + drop.quantity),
].join(' · ')
const dateFormat = new Intl.DateTimeFormat('zh-CN', { dateStyle: 'short', timeStyle: 'medium', timeZone: 'Asia/Shanghai' })
let timer: ReturnType<typeof setInterval> | undefined
let disposed = false
function startCooldown() {
  if (disposed) return
  cooldown.value = 3
  clearInterval(timer)
  timer = setInterval(() => { if (--cooldown.value <= 0) clearInterval(timer) }, 1000)
}
async function load() {
  const [next, recent] = await Promise.all([api<SoloDungeonStatus[]>('/solo-dungeons'), api<SoloDungeonLog[]>('/solo-dungeons/logs')])
  statuses.value = next
  logs.value = recent
}
function play(status: SoloDungeonStatus, sweep = false) {
  if (!canPlay(status) || (sweep && !status.progress.firstCleared)) return
  const code = encodeURIComponent(status.dungeon.code)
  void run(async () => {
    const next = await (sweep ? api<SoloDungeonResult>(`/solo-dungeons/${code}/sweep`, {})
      : api<SoloDungeonResult>(`/solo-dungeons/${code}/challenge`, {}))
    status.progress = next.progress
    waveIndex.value = 0
    result.value = next
    startCooldown()
    await Promise.all([load(), player.refresh()])
  })
}
function addAttempt(status: SoloDungeonStatus) {
  if (!canAdd(status)) return
  void run(async () => {
    await api(`/solo-dungeons/${encodeURIComponent(status.dungeon.code)}/unlock-extra`, {})
    await Promise.all([load(), player.refresh()])
    notice.value = status.dungeon.name + '今日次数 +1，已消耗一枚孤星试炼令。'
  })
}
onMounted(() => { void run(load) })
onBeforeUnmount(() => { disposed = true; clearInterval(timer) })
</script>

<template>
  <div class="solo-page">
    <nav class="trial-tabs" aria-label="试炼类型">
      <RouterLink to="/secret">组队秘境</RouterLink><RouterLink to="/solo-dungeon">单人副本</RouterLink>
    </nav>
    <div v-if="error" role="alert" class="solo-error">
      {{ error }} <PixelButton :disabled="busy" @click="run(load)">刷新</PixelButton>
    </div>
    <p v-if="notice" role="status">{{ notice }}</p>
    <p v-if="inBattle" class="solo-note">请先结束当前战斗或天劫。</p>
    <p v-if="!statuses.length && busy" role="status">正在读取副本记录…</p>
    <div v-if="current" class="trial-layout">
      <nav class="trial-paths ink-plate" aria-label="选择副本">
        <h1>单人副本</h1>
        <button v-for="entry in statuses" :key="entry.dungeon.code" :aria-pressed="entry === current" @click="selected = entry.dungeon.code">
          <strong>{{ entry.dungeon.name }}</strong>
          <span v-if="entry.progress.firstCleared" class="seal">已通</span>
          <small>{{ realmNames.get(entry.dungeon.requiredRealmOrder) }}解锁 · {{ entry.dungeon.staminaCost }} 精力</small>
        </button>
        <p>每本每日两次免费通关机会，北京时间零点重置。失败保留次数与真实气血、灵力。</p>
      </nav>
      <SoloDungeonCard :key="current.dungeon.code" :status="current"
        :realm-name="realmNames.get(current.dungeon.requiredRealmOrder) ?? '第 ' + current.dungeon.requiredRealmOrder + ' 阶'"
        :unlocked="unlocked(current)" :can-play="canPlay(current)" :pass-owned="passOwned(current)" :can-add="canAdd(current)"
        @challenge="play(current)" @sweep="play(current, true)" @add="addAttempt(current)" />
    </div>
    <p v-if="cooldown > 0" role="status" class="solo-note">{{ cooldown }} 秒后可再次挑战或扫荡</p>
    <PixelPanel class="solo-history">
      <div class="solo-history-heading"><h2>最近记录</h2><small>最近 20 条 · 北京时间</small></div>
      <p v-if="!logs.length" class="solo-note">尚无副本记录。</p>
      <ul v-else>
        <li v-for="log in logs" :key="log.id">
          <strong>{{ dungeonNames.get(log.dungeonCode) ?? log.dungeonCode }}</strong>
          <span :class="log.victory ? 'win' : 'loss'">{{ log.sweep ? '扫荡' : log.victory ? '通关' : '未通关' }}</span>
          <small>{{ log.wavesCleared }} 波<span v-if="!log.sweep"> · {{ log.rounds }} 回合</span> · {{ dateFormat.format(new Date(log.createdAt)) }}</small>
        </li>
      </ul>
    </PixelPanel>
    <PixelModal v-if="result" :title="(dungeonNames.get(result.dungeonCode) ?? '单人副本') + '战报'" dismissible @close="result = undefined">
      <p class="solo-outcome"><strong>{{ result.sweep ? '扫荡完成' : result.victory ? '挑战通关' : '挑战未通关' }}</strong> · 已通过 {{ result.wavesCleared }} 波<span v-if="!result.sweep"> · 共 {{ result.rounds }} 回合</span></p>
      <p class="solo-reward">{{ result.victory ? rewardText(result.rewards) : '已消耗本次精力。今日通关次数与真实气血、灵力保持不变。' }}</p>
      <p v-if="result.firstClear" class="solo-reward">首通礼匣已发送至山门飞书。</p>
      <div v-if="wave" class="solo-replay">
        <nav class="solo-wave-actions" aria-label="选择战报波次">
          <PixelButton v-for="(entry, index) in result.waves" :key="index" :aria-pressed="index === waveIndex"
            :tone="index === waveIndex ? 'gold' : 'jade'" @click="waveIndex = index">第 {{ index + 1 }} 波 · {{ entry.victory ? '胜' : '败' }}</PixelButton>
        </nav>
        <SnapshotReplay :key="waveIndex" :rounds="wave.battleLog" left="我方" :right="wave.name" />
      </div>
    </PixelModal>
  </div>
</template>

<style scoped>
.solo-page { display: grid; gap: 14px; min-width: 0; color: #e7ddba; overflow-wrap: anywhere; }
.solo-heading, .solo-history { padding: 18px; }
.solo-page h1, .solo-page h2 { color: #f1d797; margin: 5px 0; }
.solo-page h1 { font-size: 26px; }
.solo-page h2 { font-size: 18px; }
.solo-page p { margin: 5px 0; line-height: 1.6; font-size: 12px; }
.solo-wave-actions { display: flex; flex-wrap: wrap; gap: 5px; }
.solo-wave-actions .pixel-button, .solo-error .pixel-button { padding: 5px 8px; min-height: 31px; font-size: 12px; }
.solo-history-heading { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 5px; }
.solo-history ul { padding: 0; margin: 0; list-style: none; }
.solo-history li { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 12px; border-top: 1px solid #65745180; padding: 8px 0; font-size: 12px; }
.solo-note, .solo-history small { color: #bbcca9; }
.solo-error, .loss { color: #ffc2a4; }
.win { color: #c2e4a7; }
.solo-outcome, .solo-reward { color:var(--text-primary); }
.solo-replay { margin-top: 10px; }
@media (max-width: 720px) {
  .solo-cards { grid-template-columns: minmax(0, 1fr); }
}
</style>
