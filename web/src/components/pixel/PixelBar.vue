<script setup lang="ts">
import { computed } from 'vue'
const props = withDefaults(defineProps<{ value: number; max: number; label: string; kind: 'hp' | 'mp' | 'exp'; mode?: 'smooth' | 'segmented'; valuePosition?: 'inside' | 'outside' }>(), { mode: 'smooth', valuePosition: 'outside' })
const maximum = computed(() => Math.max(0, Number.isFinite(props.max) ? props.max : 0))
const current = computed(() => Math.min(maximum.value, Math.max(0, Number.isFinite(props.value) ? props.value : 0)))
const percent = computed(() => maximum.value ? current.value / maximum.value * 100 : 0)
</script>
<template>
  <div class="bar-row" :class="{ 'bar-value-outside': valuePosition === 'outside' }">
    <span>{{ label }}</span>
    <div class="pixel-bar" :class="[kind, 'bar-' + mode]" role="progressbar" :aria-label="label" :aria-valuenow="current" :aria-valuemax="maximum" :aria-valuemin="0" :aria-valuetext="`${value} / ${max}`">
      <div :style="{ width: percent + '%' }"></div>
      <small v-if="valuePosition === 'inside'">{{ value }} / {{ max }}</small>
    </div>
    <small v-if="valuePosition === 'outside'" class="bar-value" aria-hidden="true">{{ value }} / {{ max }}</small>
  </div>
</template>
