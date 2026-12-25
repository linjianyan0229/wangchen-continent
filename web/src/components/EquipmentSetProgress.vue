<script setup lang="ts">
import type { EquipmentSet, SetBonus } from '../types'
import { percent, statName } from '../utils/gameplay'

defineProps<{ set: EquipmentSet; count: number; members?: string[] }>()
const effectLabels: Record<string, string> = {
  thunderReduction: '雷伤减免', tribulationDamageReduction: '渡劫减伤', raidDamageBonus: '秘境增伤',
  battleStartShieldMaxHpRatio: '开场护盾', teamStartShield: '全队护盾',
}
function describe(tier: SetBonus) {
  return [
    ...Object.entries(tier.statPercent).map(([key, value]) => statName(key) + ' +' + percent(value)),
    ...Object.entries(tier.specialEffects).map(([key, value]) => effectLabels[key] + ' +' + percent(value)),
  ].join(' · ')
}
</script>

<template>
  <section class="set-progress" :class="{ detail: members }" :aria-label="set.name + '套装共鸣'">
    <strong>{{ set.name }} ({{ Math.min(count, 3) }}/3)<template v-if="count > 3"> · 已穿戴 {{ count }} 件</template></strong>
    <span v-for="tier in set.bonuses" :key="tier.pieces" :class="{ active: count >= tier.pieces }">
      {{ count >= tier.pieces ? '◆' : '◇' }} {{ tier.pieces }} 件 · {{ describe(tier) }}
    </span>
    <span v-if="members" class="members">同套法器 · {{ members.join('、') }}。同槽只计一件。</span>
  </section>
</template>

<style scoped>
.set-progress { display:flex; flex-wrap:wrap; align-items:baseline; gap:3px 14px; margin-top:7px; padding:6px 2px 0; border-top:1px solid #65745d; font-size:11px; line-height:1.6; color:#a3aea8 }
strong { color:#f2d58d }
.active { color:#a0e3ba }
.detail { display:grid; border:1px solid #b79d65; background:#ebd39b52; padding:8px 10px; font-size:12px; color:#706856 }
.detail strong { color:#694015 }
.detail .active { color:#195339; font-weight:bold }
.members { border-top:1px dashed #a88b57; padding-top:4px; color:#664e2c }
</style>
