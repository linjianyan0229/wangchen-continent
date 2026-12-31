<script setup lang="ts">
import { computed } from 'vue'
import { useSceneBackground } from '../composables/useSceneBackground'
import type { SoloDungeonStatus } from '../types'
import { assetUrl } from '../utils/assets'
import PixelButton from './pixel/PixelButton.vue'
import PixelPanel from './pixel/PixelPanel.vue'

const props = defineProps<{ status: SoloDungeonStatus; realmName: string; unlocked: boolean; canPlay: boolean; passOwned: number; canAdd: boolean }>()
defineEmits<{ challenge: []; sweep: []; add: [] }>()
const dungeon = computed(() => props.status.dungeon)
const progress = computed(() => props.status.progress)
const background = useSceneBackground(() => assetUrl(dungeon.value.background))
const backgroundImage = computed(() => 'linear-gradient(0deg,#102722,#112b21de 48%,#0a1918a8),url(' + JSON.stringify(background.value) + ')')
</script>

<template>
  <PixelPanel class="solo-card" :style="{ backgroundImage }">
    <div class="solo-card-heading">
      <div>
        <span class="eyebrow">{{ realmName }}解锁</span>
        <h2>{{ dungeon.name }}</h2>
        <p>{{ dungeon.boss.name }} · {{ dungeon.boss.title }}</p>
      </div>
      <img :src="assetUrl(dungeon.boss.portrait)" :alt="dungeon.boss.name" width="74" height="74" />
    </div>
    <p>{{ dungeon.description }}</p>
    <ol class="solo-waves" aria-label="副本波次">
      <li v-for="(entry, index) in dungeon.waves" :key="index">{{ index + 1 }} · {{ entry.name }}</li>
    </ol>
    <dl class="solo-stats">
      <div><dt>今日剩余</dt><dd>{{ Math.max(0, progress.dailyLimit - progress.dailyAttempts) }} / {{ progress.dailyLimit }}</dd></div>
      <div><dt>通关次数</dt><dd>{{ progress.totalClears }}</dd></div>
      <div><dt>最快通关</dt><dd>{{ progress.bestRounds == null ? '—' : progress.bestRounds + ' 回合' }}</dd></div>
    </dl>
    <p class="solo-note">{{ !unlocked ? '尚未解锁' : progress.firstCleared ? '已首通 · 可扫荡' : '完成首通解锁扫荡' }} · 每次 {{ dungeon.staminaCost }} 精力</p>
    <div class="solo-actions">
      <PixelButton tone="gold" :disabled="!canPlay" @click="$emit('challenge')">挑战</PixelButton>
      <PixelButton :disabled="!canPlay || !progress.firstCleared" @click="$emit('sweep')">扫荡</PixelButton>
      <PixelButton :disabled="!canAdd" @click="$emit('add')">令牌加次</PixelButton>
    </div>
    <p class="solo-note">持有令牌 {{ passOwned }} · 今日加次 {{ progress.dailyExtra }}/{{ dungeon.dailyExtraLimit }}</p>
  </PixelPanel>
</template>

<style scoped>
.solo-card { display: flex; flex-direction: column; min-width: 0; padding: 13px; background-position: center; background-size: cover; }
.solo-card-heading { display: flex; gap: 4px; align-items: center; justify-content: space-between; min-height: 78px; }
.solo-card-heading .eyebrow { color: #fff0cb; text-shadow: 0 1px 2px #071b18; }
.solo-card-heading img { flex-shrink: 0; object-fit: contain; width: clamp(42px, 5vw, 74px); height: auto; image-rendering: pixelated; }
.solo-waves { display: grid; gap: 4px; margin: 8px 0 12px; padding: 0; list-style: none; color: #dfd4a8; font-size: 11px; }
.solo-stats { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 4px; margin: auto 0 4px; font-size: 11px; }
.solo-stats div { padding: 4px 2px; min-width: 0; text-align: center; background: #0c221de6; border: 1px solid #53654f; }
.solo-stats dt { color: #bdc8a8; }
.solo-stats dd { color: #ffdfa0; margin: 2px 0 0; font-weight: bold; }
.solo-card h2 { color: #f1d797; margin: 5px 0; font-size: 18px; }
.solo-card p { margin: 5px 0; line-height: 1.6; font-size: 12px; }
.solo-note { color: #bbcca9; }
.solo-actions { display: flex; flex-wrap: wrap; gap: 5px; }
.solo-actions .pixel-button { padding: 5px 8px; min-height: 31px; font-size: 12px; }
@media (max-width: 720px) {
  .solo-card-heading img { width: 74px; }
}
</style>
