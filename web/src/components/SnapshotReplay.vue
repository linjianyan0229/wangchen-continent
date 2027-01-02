<script setup lang="ts">
import type { ReplayEvent, ReplayRound } from '../types'
defineProps<{ rounds: ReplayRound[]; left: string; right: string }>()
function effect(e: ReplayEvent) {
  const parts: string[] = []
  if (e.dodged) parts.push('被闪避')
  if (e.damage) parts.push((e.crit ? '会心 ' : '') + e.damage + ' 伤害')
  if (e.shieldAbsorbed) parts.push('护盾抵消 ' + e.shieldAbsorbed)
  if (e.healHp) parts.push('回血 ' + e.healHp)
  if (e.restoreMp) parts.push('回灵 ' + e.restoreMp)
  if (e.shieldAfter) parts.push('护盾 ' + e.shieldAfter)
  return parts.join(' · ')
}
</script>
<template>
  <ol class="replay" aria-label="逐回合战报" tabindex="0">
    <li v-for="r in rounds" :key="r.round">
      <header><b>第 {{ r.round }} 回合</b><span>剩余气血 {{ r.playerHp }} : {{ r.enemyHp }}</span></header>
      <div v-for="(e, i) in r.events" :key="i"><strong :class="e.actor">{{ e.actor === 'player' ? left : right }}</strong> · {{ e.actionName }}　{{ effect(e) }}</div>
    </li>
  </ol>
</template>
<style scoped>
.replay { margin: 14px 0 0; max-height: 46vh; overflow-y: auto; font-size: 12px; line-height: 1.9; color:var(--text-primary); overflow-wrap: anywhere; }
li { padding: 10px 0; border-top: 1px solid #9a8058; }
header { display: flex; flex-wrap: wrap; gap: 4px 12px; justify-content: space-between; color:var(--gold-bright); }
.player { color:#a1e4bf; } .enemy { color:#ffb7a6; }
</style>
