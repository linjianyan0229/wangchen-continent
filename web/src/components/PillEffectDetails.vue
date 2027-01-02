<script setup lang="ts">
import { computed } from 'vue'
import type { BreakthroughPillPreview } from '../types'
import { percent } from '../utils/gameplay'
import { percentagePoints, pillStatus } from '../utils/breakthroughPills'

const props = defineProps<{ pill: BreakthroughPillPreview }>()
const lastDose = computed(() => (props.pill.rates.at(-1) ?? 0) - (props.pill.rates.at(-2) ?? 0))
</script>

<template>
  <div class="pill-effects">
    <p v-if="pill.effectivePills">
      本阶单颗标称 +{{ percentagePoints(pill.bonus) }} 个百分点，首颗实际 +{{ percentagePoints(pill.firstDoseBonus) }} 个百分点，最多 +{{ percentagePoints(pill.effectiveBonusCap) }} 个百分点。
      <template v-if="pill.effectivePills === 1">一颗即达上限。</template>
      <template v-else-if="percentagePoints(lastDose) < percentagePoints(pill.bonus)">第 {{ pill.effectivePills }} 颗实际 +{{ percentagePoints(lastDose) }} 个百分点。</template>
    </p>
    <p v-if="pill.effectivePills" class="pill-rate-steps">叩关成功率 <span v-for="(rate, dose) in pill.rates" :key="dose">{{ dose }} 颗 {{ percent(rate) }}</span></p>
    <p v-if="pill.shieldMaxHpRatio">用丹并叩关成功后，开劫获得最大气血 {{ percent(pill.shieldMaxHpRatio) }} 的护盾。多颗不叠加护盾。</p>
    <p v-if="pill.effectivePills && pill.shieldMaxHpRatio">叩关成功率不代表渡劫存活率。</p>
    <p v-if="pill.unavailableReason">{{ pillStatus[pill.unavailableReason] }}。</p>
  </div>
</template>

<style scoped>
.pill-effects { margin-block: 6px; color: inherit; }
.pill-effects p { margin: 3px 0; font-size: 12px; line-height: 1.6; }
.pill-rate-steps span { display: inline-block; margin-inline-start: 8px; }
</style>
