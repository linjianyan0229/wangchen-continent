<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { api } from '../api'
import type { TowerLog, TowerResult, TowerStatus } from '../types'
import PixelPanel from './pixel/PixelPanel.vue'
import PixelButton from './pixel/PixelButton.vue'
import PixelModal from './pixel/PixelModal.vue'
import SnapshotReplay from './SnapshotReplay.vue'
import { battleAsset } from './battle/battleSnapshot'
import { assetUrl } from '../utils/assets'
import { useSceneBackground } from '../composables/useSceneBackground'
import { usePlayerAction } from '../composables/usePlayerAction'
import { usePlayerStore, useGameDataStore } from '../stores/game'

const player = usePlayerStore()
const towerBackground = useSceneBackground(() => assetUrl('scenes/锁妖塔.webp'))
const status = ref<TowerStatus>()
const logs = ref<TowerLog[]>([])
const result = ref<TowerResult>()
const data = useGameDataStore()
const { busy, error, run } = usePlayerAction()
const cooldown = ref(0)
let timer: ReturnType<typeof setInterval> | undefined
const guardName = ref('')
const rewardText = computed(() => {
  const reward = result.value?.rewards
  if (!reward?.exp) return ''
  const drops = (reward.items ?? []).map(drop => {
    const item = data.bundle?.items.find(i => i.code === drop.itemCode)
    return (item?.name ?? '材料') + ' ×' + drop.quantity
  })
  return ['灵石 +' + reward.spiritStones, '修为 +' + reward.exp, ...drops].join(' · ')
})
async function load() {
  const [next, recent] = await Promise.all([api<TowerStatus>('/tower/status'), api<TowerLog[]>('/tower/logs')])
  status.value = next
  logs.value = recent
}
function challenge() {
  if (!status.value || cooldown.value) return
  guardName.value = status.value.nextGuardPreview?.name ?? '守卫'
  void run(async () => {
    result.value = await api<TowerResult>('/tower/challenge', {})
    cooldown.value = 3
    timer = setInterval(() => { if (--cooldown.value <= 0) clearInterval(timer) }, 1000)
    await Promise.all([load(), player.refresh()])
  })
}
onMounted(() => { void run(load) })
onBeforeUnmount(() => clearInterval(timer))
</script>

<template>
  <div class="tower-page">
    <PixelPanel class="tower-hero" :style="{ backgroundImage: 'linear-gradient(120deg,#061c1bf5 0%,#102921a8 50%,#13252433),url(' + JSON.stringify(towerBackground) + ')' }">
      <span class="eyebrow">锁妖问道 · 百层试锋</span>
      <h1>锁妖塔</h1>
      <p>每周一重登百层，历史最高层永久留名。限 20 回合，不损气血、灵力和精力。</p>
      <div v-if="status" class="tower-stats">
        <span>本周第 <b>{{ status.weeklyFloor }}</b> 层</span><span>历史最高 <b>{{ status.bestFloor }}</b> 层</span><span>今日领奖 <b>{{ status.dailyAttempts }}/{{ status.maxDailyAttempts }}</b></span>
      </div>
      <PixelButton tone="gold" :disabled="busy || cooldown > 0 || !status || status.nextFloor > 100 || status.dailyAttempts >= status.maxDailyAttempts" @click="challenge">{{ !status ? '读取中…' : busy ? '推演中…' : cooldown ? cooldown + ' 秒后可挑战' : status.dailyAttempts >= status.maxDailyAttempts ? '今日已领满' : status.nextFloor <= 100 ? '挑战第 ' + status.nextFloor + ' 层' : '本周已登顶' }}</PixelButton>
      <p v-if="error" class="tower-error" role="alert">{{ error }} <button :disabled="busy" @click="run(load)">刷新</button></p>
    </PixelPanel>
    <PixelPanel v-if="status" class="tower-guard">
      <img v-if="status.nextGuardPreview" class="guard" :src="battleAsset(status.nextGuardPreview.portrait, 'actors', '赤眼妖狼.png')" alt="" />
      <div class="tower-section-heading"><div><span class="eyebrow">下一关</span><h2>{{ status.nextGuardPreview?.name ?? '百层登顶' }}</h2></div><span v-if="status.nextGuardPreview" class="guard-badge">{{ status.nextGuardPreview.greatBoss ? '大首领' : status.nextGuardPreview.boss ? '首领层' : '守卫层' }}</span></div>
      <p v-if="status.nextGuardPreview">第 {{ status.nextGuardPreview.floor }} 层 · 每 5 层首领，每 10 层大首领。</p>
      <p v-else>你已完成本周锁妖塔登临。</p>
      <div class="tower-week-rank"><strong>本周榜 · 前十</strong><span v-if="!status.weekRankingTop10.length">虚位以待</span><span v-for="(row, index) in status.weekRankingTop10" :key="index">{{ index + 1 }} · {{ row.name }} · {{ row.floor }} 层</span></div>
    </PixelPanel>
    <PixelPanel class="tower-logs">
      <div class="tower-section-heading"><div><span class="eyebrow">试锋留痕</span><h2>最近挑战</h2></div><small>仅展示最近 20 条</small></div>
      <p v-if="!logs.length" class="tower-empty">尚无挑战记录。</p>
      <div v-for="log in logs" v-else :key="log.id" class="tower-log-row"><strong>第 {{ log.floor }} 层</strong><span :class="log.victory ? 'win' : 'lose'">{{ log.victory ? '胜' : '败' }}</span><small>{{ log.rounds }} 回合 · {{ new Date(log.createdAt).toLocaleString('zh-CN', { hour12: false }) }}</small></div>
    </PixelPanel>
    <PixelModal v-if="result" title="锁妖塔战报" dismissible @close="result = undefined">
      <div class="tower-result"><strong>{{ result.victory ? '第 ' + result.floor + ' 层告捷' : '第 ' + result.floor + ' 层暂未突破' }}</strong><p>{{ result.victory ? rewardText || '本层奖励已入囊。' : '不损真实状态，可稍后再次试锋。' }}</p></div>
      <SnapshotReplay :rounds="result.battleLog" left="我方" :right="guardName" />
    </PixelModal>
  </div>
</template>

<style scoped>
.tower-page{display:flex;flex-direction:column;gap:16px;min-width:0}.tower-hero{padding:28px;background-position:center;background-size:cover}.tower-hero h1{margin:8px 0;color:#f4d995;font-size:30px;letter-spacing:5px}.tower-hero p,.tower-guard p{color:#c5d0b5;line-height:1.8;font-size:12px}.tower-stats{display:flex;flex-wrap:wrap;gap:8px 20px;margin:18px 0;color:#ead7a4;font-size:12px}.tower-stats b{font-size:18px;color:#ffe39a}.tower-error{color:#ffc3a6!important}.tower-section-heading{display:flex;align-items:center;justify-content:space-between;gap:12px}.tower-section-heading h2{margin:5px 0;color:#e9d39b;font-size:18px}.tower-section-heading small{color:#9fb59a}.tower-guard,.tower-logs{padding:20px}.guard-badge{padding:5px 9px;border:1px solid #bd9c5c;color:#f5d58e;background:#3a3c25}.tower-week-rank{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:7px;margin-top:18px;color:#c4d0b4;font-size:11px}.tower-week-rank strong{color:#f1d493}.tower-log-row{display:grid;grid-template-columns:100px 44px minmax(0,1fr);gap:10px;align-items:center;padding:11px 0;border-bottom:1px solid #71826655;color:#dcd4b5;font-size:12px}.tower-log-row small{color:#9fb29b}.win{color:#9ddd9c}.lose{color:#e89c82}.tower-empty{padding:22px 0;color:#9aa88f;text-align:center}.tower-result{padding:14px;border:1px solid #a8874e;background:#3a3824;color:#ead6a0;line-height:1.8}.tower-result strong{font-size:18px}.guard { float:right; width:86px; height:86px; object-fit:contain; image-rendering:pixelated; margin-left:8px; }
.tower-week-rank { clear:both; padding-top:14px; } .tower-section-heading { flex-wrap:wrap; }
.tower-result p { color:#f1d8ae; }
@media(max-width:640px){.tower-hero{padding:22px 18px}.guard{width:64px;height:64px}.tower-log-row{grid-template-columns:70px 36px minmax(0,1fr);font-size:11px}.tower-log-row small{font-size:9px}}
</style>
