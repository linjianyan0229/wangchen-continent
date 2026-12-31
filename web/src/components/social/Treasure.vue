<script setup lang="ts">
import { assetUrl } from '../../utils/assets'
import { computed } from 'vue'
import { useGameDataStore } from '../../stores/game'
import EnhanceBadge from '../EnhanceBadge.vue'
import { enhanceBonus, signed, statLabels, statName } from '../../utils/gameplay'
import { amount } from './panel'

const props = defineProps<{ code: string; quantity: number; extra?: unknown; snapshot?: unknown; detail?: boolean }>()
const data = useGameDataStore()
const config = computed(() => data.bundle?.items.find(item => item.code === props.code))
function fields(value: unknown): Record<string, unknown> {
  return value && typeof value === 'object' ? value as Record<string, unknown> : {}
}
const name = computed(() => config.value?.name || String(fields(props.snapshot).name || props.code))
const level = computed(() => Number(fields(props.extra ?? fields(props.snapshot).extraData).enhanceLevel ?? 0))
const affixes = computed(() => {
  const rows = fields(props.extra ?? fields(props.snapshot).extraData).affixes
  if (!Array.isArray(rows)) return []
  return rows.map(value => {
    const a = fields(value)
    return [a.name || a.code, statName(String(a.stat)), signed(Number(a.value))].join(' ')
  })
})
const stats = computed(() => statLabels.flatMap(({ key, label }) => {
  const n = config.value?.baseStats?.[key]
  return n ? [label + signed(n) + (level.value ? ' 淬炼 +' + enhanceBonus(n, level.value) : '')] : []
}).join(' · '))
</script>

<template>
  <div class="treasure" :title="[name, config?.description, stats, ...affixes].filter(Boolean).join('\n')">
    <div class="treasure-image"><img :src="assetUrl('icons/' + (config?.icon || '储物袋.png'))" alt="" width="44" height="44" /><EnhanceBadge :level="level" /></div>
    <div>
      <strong>{{ name }} <span>×{{ amount(quantity) }}</span></strong>
      <div v-if="detail && config?.description" class="attributes">{{ config.description }}</div>
      <div v-if="detail && stats" class="attributes">{{ stats }}</div>
      <div v-for="(text, i) in affixes" :key="i" class="attribute">{{ text }}</div>
    </div>
  </div>
</template>

<style scoped>
.treasure { display:flex; align-items:center; gap:10px; min-width:0; text-align:left; overflow-wrap:anywhere; line-height:1.6 }
.treasure-image { flex:none }
.treasure img { flex:none; background:#102623; border:1px solid #a38753; box-shadow:inset 0 0 0 2px #233f37; padding:3px }
.treasure strong { font-size:15px }
.treasure span, .attributes, .attribute { font-size:12px; font-weight:400 }
.attribute { color:#98d9bd }
.modal-wrap .attribute { color:#18564a }
</style>
